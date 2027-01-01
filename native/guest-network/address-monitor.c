// Chromium requests link and address snapshots. Wine subscribes to address
// changes only. Both use the same read-only source after a denied native bind.
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <ifaddrs.h>
#include <net/if.h>
#include <netinet/in.h>
#include <linux/if.h>
#include <linux/rtnetlink.h>
#include <poll.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/inotify.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/syscall.h>
#include <unistd.h>

struct address {
    struct address *next;
    struct ifinfomsg link;
    char name[IFNAMSIZ];
    struct nlmsghdr msg;
    // Address payload follows msg.
};

static void release(struct address *a) {
    while (a) {
        struct address *next = a->next;
        free(a);
        a = next;
    }
}

static int snapshot(struct address **head) {
    int route = socket(AF_NETLINK, SOCK_RAW | SOCK_CLOEXEC, NETLINK_ROUTE);
    if (route < 0) return -1;
    int ctl = socket(AF_INET, SOCK_DGRAM | SOCK_CLOEXEC, 0);
    int result = -1;
    struct { struct nlmsghdr h; struct ifaddrmsg a; } request = {
        .h = {.nlmsg_len = sizeof(request), .nlmsg_type = RTM_GETADDR,
              .nlmsg_flags = NLM_F_DUMP | NLM_F_REQUEST}
    };
    if (ctl < 0 || send(route, &request, sizeof(request), 0) < 0) goto done;
    for (;;) {
        _Alignas(struct nlmsghdr) char buf[32768];
        int n = TEMP_FAILURE_RETRY(recv(route, buf, sizeof(buf), 0));
        if (n <= 0) break;
        for (struct nlmsghdr *h = (void *)buf; NLMSG_OK(h, (unsigned)n); h = NLMSG_NEXT(h, n)) {
            if (h->nlmsg_type == NLMSG_ERROR || (h->nlmsg_flags & NLM_F_DUMP_INTR)) goto done;
            if (h->nlmsg_type == NLMSG_DONE) { result = 0; goto done; }
            if (h->nlmsg_type != RTM_NEWADDR) continue;
            struct ifaddrmsg *ifa = NLMSG_DATA(h);
            struct ifreq req = {.ifr_ifindex = ifa->ifa_index};
            if (ioctl(ctl, SIOCGIFNAME, &req) || ioctl(ctl, SIOCGIFFLAGS, &req)) {
                if (errno == ENODEV) continue; // disappeared during dump
                goto done;
            }
            struct address *a = calloc(1, sizeof(*a) + NLMSG_PAYLOAD(h, 0));
            if (!a) goto done;
            memcpy(a->name, req.ifr_name, IFNAMSIZ);
            a->link.ifi_index = ifa->ifa_index;
            a->link.ifi_flags = (unsigned short)req.ifr_flags;
            // The legacy ioctl has 16 flag bits. Translate its operational
            // state to the online predicate used by AddressTrackerLinux.
            if (req.ifr_flags & IFF_RUNNING) a->link.ifi_flags |= IFF_LOWER_UP;
            memcpy(&a->msg, h, h->nlmsg_len);
            a->next = *head;
            *head = a;
        }
    }
done:
    close(route);
    if (ctl >= 0) close(ctl);
    return result;
}

static int emit(int fd, struct nlmsghdr *h, int type, unsigned seq) {
    h->nlmsg_type = type;
    h->nlmsg_seq = seq;
    h->nlmsg_pid = 0;
    return TEMP_FAILURE_RETRY(send(fd, h, h->nlmsg_len, MSG_NOSIGNAL)) < 0 ? -1 : 0;
}

static int link_event(int fd, struct address *a, int type, unsigned seq) {
    struct { struct nlmsghdr h; struct ifinfomsg link; } msg = {
        .h = {.nlmsg_len = sizeof(msg)}, .link = a->link
    };
    return emit(fd, &msg.h, type, seq);
}

static int contains(struct address *list, struct address *a, int link) {
    struct ifaddrmsg *x = NLMSG_DATA(&a->msg);
    for (; list; list = list->next) {
        if (list->link.ifi_index != a->link.ifi_index) continue;
        if (link) return 1;
        struct ifaddrmsg *y = NLMSG_DATA(&list->msg);
        if (x->ifa_family != y->ifa_family || x->ifa_prefixlen != y->ifa_prefixlen) continue;
        int n = IFA_PAYLOAD(&a->msg), m = IFA_PAYLOAD(&list->msg);
        for (struct rtattr *r = IFA_RTA(x); RTA_OK(r,n); r = RTA_NEXT(r,n)) {
            if (r->rta_type != IFA_ADDRESS) continue;
            for (struct rtattr *s = IFA_RTA(y); RTA_OK(s,m); s = RTA_NEXT(s,m))
                if (s->rta_type == IFA_ADDRESS && s->rta_len == r->rta_len &&
                    !memcmp(RTA_DATA(r), RTA_DATA(s), RTA_PAYLOAD(r))) return 1;
        }
    }
    return 0;
}

// Android may allow address dumps but deny the link dump used by glibc.
// Only interfaces with an address are visible through this fallback.
struct if_nameindex *if_nameindex(void) {
    struct if_nameindex *(*original)(void) = dlsym(RTLD_NEXT, "if_nameindex");
    if (!original) { errno = ENOSYS; return NULL; }
    struct if_nameindex *names = original();
    if (names || errno != EACCES) return names;

    struct address *head = NULL;
    if (snapshot(&head)) { release(head); return NULL; }
    size_t count = 0;
    for (struct address *a = head; a; a = a->next)
        if (!contains(a->next, a, 1)) ++count;
    names = calloc(count + 1, sizeof(*names));
    if (names) {
        size_t i = 0;
        for (struct address *a = head; a; a = a->next) {
            if (contains(a->next, a, 1)) continue;
            names[i].if_name = strdup(a->name);
            if (!names[i].if_name) {
                if_freenameindex(names);
                names = NULL;
                break;
            }
            names[i++].if_index = a->link.ifi_index;
        }
    }
    release(head);
    return names;
}

// Linux glibc frees the entire getifaddrs list in a single free(head).
struct interface {
    struct ifaddrs item;
    char name[IFNAMSIZ];
    union ip { struct sockaddr_in v4; struct sockaddr_in6 v6; } addr, mask;
};

static int fill_interface(struct interface *out, const struct address *a) {
    const struct ifaddrmsg *ifa = NLMSG_DATA(&a->msg);
    int family = ifa->ifa_family;
    if (family != AF_INET && family != AF_INET6) return 0;
    unsigned bytes = family == AF_INET ? sizeof(struct in_addr) : sizeof(struct in6_addr);
    const void *ip = NULL;
    int remaining = IFA_PAYLOAD(&a->msg);
    for (struct rtattr *r = IFA_RTA(ifa); RTA_OK(r, remaining); r = RTA_NEXT(r, remaining)) {
        if (RTA_PAYLOAD(r) != bytes) continue;
        if (r->rta_type == IFA_ADDRESS) ip = RTA_DATA(r);
        if (r->rta_type == IFA_LOCAL) { ip = RTA_DATA(r); break; }
    }
    if (!ip) return 0;

    memcpy(out->name, a->name, IFNAMSIZ);
    out->item.ifa_name = out->name;
    out->item.ifa_flags = a->link.ifi_flags;
    out->item.ifa_addr = (struct sockaddr *)&out->addr;
    out->item.ifa_netmask = (struct sockaddr *)&out->mask;
    out->item.ifa_addr->sa_family = out->item.ifa_netmask->sa_family = family;
    unsigned char *mask;
    if (family == AF_INET) {
        memcpy(&out->addr.v4.sin_addr, ip, bytes);
        mask = (unsigned char *)&out->mask.v4.sin_addr;
    } else {
        memcpy(&out->addr.v6.sin6_addr, ip, bytes);
        if (IN6_IS_ADDR_LINKLOCAL(&out->addr.v6.sin6_addr))
            out->addr.v6.sin6_scope_id = ifa->ifa_index;
        mask = out->mask.v6.sin6_addr.s6_addr;
    }
    for (unsigned bit = 0; bit < ifa->ifa_prefixlen && bit < bytes * 8; ++bit)
        mask[bit / 8] |= 0x80u >> (bit % 8);
    return 1;
}

int getifaddrs(struct ifaddrs **result) {
    int (*original)(struct ifaddrs **) = dlsym(RTLD_NEXT, "getifaddrs");
    if (!original) { errno = ENOSYS; return -1; }
    int status = original(result);
    if (!status || errno != EACCES || !getenv("SPATIAL_WINE_NETWORK")) return status;

    struct address *head = NULL;
    if (snapshot(&head)) { release(head); return -1; }
    size_t count = 0;
    for (struct address *a = head; a; a = a->next) ++count;
    struct interface *entries = calloc(count, sizeof(*entries));
    if (!entries && count) { release(head); return -1; }
    size_t used = 0;
    for (struct address *a = head; a; a = a->next) {
        if (!fill_interface(&entries[used], a)) continue;
        if (used) entries[used - 1].item.ifa_next = &entries[used].item;
        ++used;
    }
    release(head);
    if (!used) free(entries);
    *result = used ? &entries[0].item : NULL;
    return 0;
}

struct monitor { int peer, watch, links; struct address *addresses; };

static void dispose(struct monitor *m) {
    close(m->peer);
    if (m->watch >= 0) close(m->watch);
    release(m->addresses);
    free(m);
}

static int refresh(struct monitor *m) {
    struct address *old = m->addresses, *fresh = NULL;
    if (snapshot(&fresh)) { release(fresh); return -1; }
    m->addresses = fresh;
    int fd = m->peer, result = 0;
    for (struct address *a = old; a && !result; a = a->next) {
        if (!contains(fresh, a, 0)) result = emit(fd, &a->msg, RTM_DELADDR, 0);
        if (m->links && !result && !contains(fresh, a, 1)) result = link_event(fd, a, RTM_DELLINK, 0);
    }
    for (struct address *a = fresh; a && !result; a = a->next) {
        if (m->links || !contains(old, a, 0)) result = emit(fd, &a->msg, RTM_NEWADDR, 0);
        if (m->links && !result) result = link_event(fd, a, RTM_NEWLINK, 0);
    }
    release(old);
    return result;
}

static void *serve(void *arg) {
    struct monitor *m = arg;
    int fd = m->peer;
    struct pollfd fds[] = {{fd, POLLIN, 0}, {m->watch, POLLIN, 0}};
    while (TEMP_FAILURE_RETRY(poll(fds, 2, -1)) > 0) {
        if (fds[0].revents & (POLLHUP | POLLERR)) break;
        if (fds[0].revents & POLLIN) {
            struct nlmsghdr q;
            if (recv(fd, &q, sizeof(q), 0) < (ssize_t)sizeof(q)) break;
            if (q.nlmsg_type != RTM_GETADDR && q.nlmsg_type != RTM_GETLINK) break;
            for (struct address *a = m->addresses; a; a = a->next) {
                if (q.nlmsg_type == RTM_GETADDR) {
                    if (emit(fd, &a->msg, RTM_NEWADDR, q.nlmsg_seq)) goto done;
                } else if (!contains(a->next, a, 1) &&
                           link_event(fd, a, RTM_NEWLINK, q.nlmsg_seq)) goto done;
            }
            struct nlmsghdr end = {.nlmsg_len = sizeof(end)};
            if (emit(fd, &end, NLMSG_DONE, q.nlmsg_seq)) break;
        }
        if (fds[1].revents & POLLIN) {
            char events[1024];
            if (read(m->watch, events, sizeof(events)) <= 0 || refresh(m)) break;
        }
    }
done:
    dispose(m);
    return NULL;
}

int bind(int fd, const struct sockaddr *addr, socklen_t size) {
    int result = syscall(SYS_bind, fd, addr, size);
    if (!result || errno != EACCES || size != sizeof(struct sockaddr_nl) ||
        addr->sa_family != AF_NETLINK) return result;
    const struct sockaddr_nl *nl = (const void *)addr;
    const unsigned addresses = RTMGRP_IPV4_IFADDR | RTMGRP_IPV6_IFADDR;
    const unsigned groups = addresses | RTMGRP_NOTIFY | RTMGRP_LINK;
    int wine = nl->nl_groups == addresses && getenv("SPATIAL_WINE_NETWORK");
    if ((!wine && nl->nl_groups != groups) || nl->nl_pid) return result;
    int protocol;
    socklen_t len = sizeof(protocol);
    if (getsockopt(fd, SOL_SOCKET, SO_PROTOCOL, &protocol, &len) || protocol != NETLINK_ROUTE)
        goto denied;
    struct monitor *m = calloc(1, sizeof(*m));
    if (!m) goto denied;
    int pair[2];
    if (socketpair(AF_UNIX, SOCK_SEQPACKET | SOCK_CLOEXEC, 0, pair)) { free(m); goto denied; }
    m->peer = pair[1];
    m->links = !wine;
    m->watch = inotify_init1(IN_CLOEXEC);
    pthread_t worker;
    if (m->watch < 0 || inotify_add_watch(m->watch, "/run/spatialdesktop/network-change", IN_ATTRIB) < 0 ||
        snapshot(&m->addresses) || pthread_create(&worker, NULL, serve, m)) {
        dispose(m);
        close(pair[0]);
        goto denied;
    }
    pthread_detach(worker);
    int replacement = dup3(pair[0], fd, O_CLOEXEC);
    close(pair[0]);
    if (replacement >= 0) return 0;
denied:
    errno = EACCES;
    return -1;
}
