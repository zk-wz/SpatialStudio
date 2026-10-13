/* Local development transport only; relays bytes without inspecting HTTP/TLS. */
#define WIN32_LEAN_AND_MEAN
#include <winsock2.h>
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef struct { SOCKET peer; struct sockaddr_in target; } Connection;
static volatile LONG connections;
static SOCKET listener(int port) {
    SOCKET s = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    BOOL exclusive = TRUE;
    struct sockaddr_in a = {0};
    a.sin_family = AF_INET; a.sin_addr.s_addr = htonl(INADDR_LOOPBACK); a.sin_port = htons(port);
    if (s == INVALID_SOCKET || setsockopt(s, SOL_SOCKET, SO_EXCLUSIVEADDRUSE, (char*)&exclusive, sizeof(exclusive)) || bind(s, (struct sockaddr*)&a, sizeof(a)) || listen(s, 16)) {
        fprintf(stderr,"Loopback listener failed: %d\n",WSAGetLastError());
        if (s != INVALID_SOCKET) closesocket(s);
        return INVALID_SOCKET;
    }
    return s;
}
static DWORD WINAPI relay(void *data) {
    Connection *c = data;
    SOCKET other = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    DWORD timeout = 30000;
    char buffer[65536];
    int ended[2] = {0,0};
    unsigned long long bytes[2] = {0,0};
    const char *reason = "eof";
    int error = 0;
    setsockopt(c->peer, SOL_SOCKET, SO_SNDTIMEO, (char*)&timeout, sizeof(timeout));
    setsockopt(other, SOL_SOCKET, SO_SNDTIMEO, (char*)&timeout, sizeof(timeout));
    if (other == INVALID_SOCKET || connect(other, (struct sockaddr*)&c->target, sizeof(c->target))) { reason="connect"; error=WSAGetLastError(); goto done; }
    while (1) {
        fd_set readset; FD_ZERO(&readset); if(!ended[0]) FD_SET(c->peer, &readset); if(!ended[1]) FD_SET(other, &readset);
        struct timeval wait = {30, 0};
        int selected = select(0, &readset, NULL, NULL, &wait);
        if (selected <= 0) { reason=selected ? "select" : "idle"; error=selected ? WSAGetLastError() : 0; break; }
        SOCKET sources[2] = {c->peer, other}, destinations[2] = {other, c->peer};
        for (int i = 0; i < 2; ++i) if (FD_ISSET(sources[i], &readset)) {
            int count = recv(sources[i], buffer, sizeof(buffer), 0), offset = 0;
            if (count < 0) { reason="recv"; error=WSAGetLastError(); goto done; }
            if (count == 0) { ended[i]=1; shutdown(destinations[i],SD_SEND); if(ended[0] && ended[1]) goto done; continue; }
            while (offset < count) {
                int n = send(destinations[i], buffer + offset, count - offset, 0);
                if (n <= 0) { reason="send"; error=WSAGetLastError(); goto done; }
                offset += n;
                bytes[i] += n;
            }
        }
    }
done:
    fprintf(stderr,"Relay closed port=%u reason=%s error=%d upstream=%llu downstream=%llu\n",ntohs(c->target.sin_port),reason,error,bytes[0],bytes[1]);
    fflush(stderr);
    closesocket(c->peer); if (other != INVALID_SOCKET) closesocket(other);
    free(c); InterlockedDecrement(&connections); return 0;
}
int main(int argc, char **argv) {
    WSADATA w; if (WSAStartup(MAKEWORD(2,2), &w)) return 1;
    if (argc == 3 && !strcmp(argv[1], "--stop")) {
        SOCKET s = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
        struct sockaddr_in a = {0}; a.sin_family=AF_INET; a.sin_addr.s_addr=htonl(INADDR_LOOPBACK); a.sin_port=htons(atoi(argv[2]));
        int failed=connect(s,(struct sockaddr*)&a,sizeof(a));
        if (!failed) send(s,"stop",4,0);
        closesocket(s); return failed ? 1 : 0;
    }
    if (argc != 5) return 2;
    struct sockaddr_in target = {0}; target.sin_family=AF_INET;
    target.sin_addr.s_addr=inet_addr(argv[1]); if (target.sin_addr.s_addr==INADDR_NONE) return 2;
    SOCKET sockets[3];
    for (int i=0;i<3;++i) { int p=atoi(argv[i+2]); if (p<(i==2?0:1) || p>65535) return 2; sockets[i]=listener(i==2?p:0); if(sockets[i]==INVALID_SOCKET) return 3; }
    int ports[3]; for(int i=0;i<3;++i) {struct sockaddr_in a;int n=sizeof(a);getsockname(sockets[i],(struct sockaddr*)&a,&n);ports[i]=ntohs(a.sin_port);}
    printf("Loopback relay ready %d %d %d\n",ports[0],ports[1],ports[2]); fflush(stdout);
    while (1) {
        fd_set set; FD_ZERO(&set); for(int i=0;i<3;++i) FD_SET(sockets[i],&set);
        if (select(0,&set,NULL,NULL,NULL)<=0) break;
        if (FD_ISSET(sockets[2],&set)) {
            SOCKET s=accept(sockets[2],NULL,NULL); char b[4]; DWORD timeout=1000;
            setsockopt(s,SOL_SOCKET,SO_RCVTIMEO,(char*)&timeout,sizeof(timeout));
            int stop=recv(s,b,4,MSG_WAITALL)==4 && !memcmp(b,"stop",4); closesocket(s); if(stop) break;
        }
        for(int i=0;i<2;++i) if(FD_ISSET(sockets[i],&set)) {
            SOCKET s=accept(sockets[i],NULL,NULL);
            if(s==INVALID_SOCKET) continue;
            if(InterlockedIncrement(&connections)>16) { InterlockedDecrement(&connections); closesocket(s); continue; }
            Connection *c=malloc(sizeof(*c)); if(!c) {InterlockedDecrement(&connections);closesocket(s);continue;}
            c->peer=s; c->target=target; c->target.sin_port=htons(atoi(argv[i+2]));
            HANDLE thread=CreateThread(NULL,0,relay,c,0,NULL);
            if(thread) CloseHandle(thread); else {free(c);closesocket(s);InterlockedDecrement(&connections);}
        }
    }
    for(int i=0;i<3;++i) closesocket(sockets[i]);
    WSACleanup(); return 0;
}
