#define _GNU_SOURCE
#include "local-desc-metadata.h"
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>
static int cases;
static void check(const void *body,size_t size,int expected) {
 FILE *f=tmpfile();assert(f && fwrite(body,1,size,f)==size && !fflush(f));rewind(f);
 char name[1024],version[1024];assert(local_desc_metadata_check(f,name,version)==expected);
 if(expected) assert(!strcmp(name,"sample")&&!strcmp(version,"1.0-1"));
 assert(!fclose(f));cases++;
}
int main(void) {
 const char *good[]={"%NAME%\nsample\n\n%VERSION%\n1.0-1\n\n","%VERSION%\n1.0-1\n\n%NAME%\nsample\n\n%FUTURE_KEY%\nvalue\nother\n\n","%NAME%\nsample\n\n%VERSION%\n1.0-1\n\n%DESC%\n\n","\n%NAME%\nsample\n\n%VERSION%\n1.0-1\n\n\n"};
 for(size_t i=0;i<sizeof(good)/sizeof(good[0]);i++)check(good[i],strlen(good[i]),1);
 const char *bad[]={"","%NAME%\nsample\n\n","%VERSION%\n1.0-1\n\n","%NAME%\n\n%VERSION%\n1.0-1\n\n","%NAME%\nsample\nextra\n\n%VERSION%\n1.0-1\n\n","%NAME%\nsample\n\n%VERSION%\n1.0-1","%NAME%\nsample\n\n%VERSION%\n1.0-1\n","%NAME%\nsample\n\n%VERSION%\n1.0-1\n\n%NAME%\nsample\n\n","%NAME%\nsample\n\n%VERSION%\n1.0-1\n\n%FUTURE%\nv\n\n%FUTURE%\nw\n\n","junk\n\n","%%\n\n","%bad%\n\n","%DESC%\n"};
 for(size_t i=0;i<sizeof(bad)/sizeof(bad[0]);i++)check(bad[i],strlen(bad[i]),0);
 const char nul[]="%NAME%\nsample\0tail\n\n%VERSION%\n1.0-1\n\n";check(nul,sizeof(nul)-1,0);
 char longline[2048];strcpy(longline,good[0]);strcat(longline,"%DESC%\n");size_t pos=strlen(longline);
 memset(longline+pos,'x',1022);strcpy(longline+pos+1022,"\n\n");check(longline,strlen(longline),1);
 longline[pos+1022]='x';strcpy(longline+pos+1023,"\n\n");check(longline,strlen(longline),0);
 char sections[8192];strcpy(sections,good[0]);
 for(int i=0;i<62;i++){char field[80];snprintf(field,sizeof(field),"%%FUTURE_%d%%\nvalue\n\n",i);strcat(sections,field);}
 check(sections,strlen(sections),1);strcat(sections,"%EXTRA%\nvalue\n\n");check(sections,strlen(sections),0);
 char *huge=malloc(MAX_DESC_BYTES+1);assert(huge);memset(huge,'\n',MAX_DESC_BYTES+1);
 memcpy(huge,good[0],strlen(good[0]));check(huge,MAX_DESC_BYTES+1,0);free(huge);
 printf("local desc framing: %d cases PASS\n",cases);return 0;
}
