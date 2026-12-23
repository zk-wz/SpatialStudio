// Chromium AddressTrackerLinux requests two snapshots, then polls the same fd.
// Only serve that read-only subscription when Android denies the native bind.
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <net/if.h>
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

struct monitor { int peer, watch; struct address *addresses; };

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
        if (!result && !contains(fresh, a, 1)) result = link_event(fd, a, RTM_DELLINK, 0);
    }
    release(old);
    for (struct address *a = fresh; a && !result; a = a->next)
        result = emit(fd, &a->msg, RTM_NEWADDR, 0) || link_event(fd, a, RTM_NEWLINK, 0);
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
    const unsigned groups = RTMGRP_IPV4_IFADDR | RTMGRP_IPV6_IFADDR | RTMGRP_NOTIFY | RTMGRP_LINK;
    if (nl->nl_groups != groups || nl->nl_pid) return result;
    int protocol;
    socklen_t len = sizeof(protocol);
    if (getsockopt(fd, SOL_SOCKET, SO_PROTOCOL, &protocol, &len) || protocol != NETLINK_ROUTE)
        goto denied;
    struct monitor *m = calloc(1, sizeof(*m));
    if (!m) goto denied;
    int pair[2];
    if (socketpair(AF_UNIX, SOCK_SEQPACKET | SOCK_CLOEXEC, 0, pair)) { free(m); goto denied; }
    m->peer = pair[1];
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
