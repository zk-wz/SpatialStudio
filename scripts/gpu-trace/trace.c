#define _GNU_SOURCE
#define VK_NO_PROTOTYPES
#include <vulkan/vk_layer.h>
#define __user
#include "msm_kgsl.h"
#undef __user
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/uio.h>
#include <time.h>
#include <unistd.h>

/* Process-scoped diagnostics. No GPU commands, waits, arguments or results are changed. */
static pthread_mutex_t log_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_mutex_t state_lock = PTHREAD_MUTEX_INITIALIZER;
static int log_fd = -1;
static char log_path[1024];
static size_t log_size;
static const size_t log_limit = 4 * 1024 * 1024;
static atomic_uint_fast64_t sequence = 1;
static _Thread_local uint64_t submit_id;
static _Thread_local int in_ioctl;
static uint64_t ns(clockid_t clock) {
    struct timespec t;
    clock_gettime(clock, &t);
    return (uint64_t)t.tv_sec * 1000000000ull + (uint64_t)t.tv_nsec;
}
static int open_log(void) {
    int fd=open(log_path, O_WRONLY | O_APPEND | O_CREAT | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK, 0600);
    struct stat st;
    if(fd>=0 && (fstat(fd,&st) || !S_ISREG(st.st_mode) || st.st_uid!=getuid() || (st.st_mode & 0077))) {
        close(fd);
        return -1;
    }
    return fd;
}
__attribute__((constructor)) static void initialize_log(void) {
    const char *path = getenv("SPATIAL_GPU_TRACE_FILE");
    if (!path || path[0] != '/' || strlen(path) > sizeof(log_path)-4) return;
    memcpy(log_path, path, strlen(path)+1);
    log_fd = open_log();
    struct stat st;
    if (log_fd >= 0 && (fstat(log_fd, &st) || !S_ISREG(st.st_mode) || st.st_uid != getuid() || (st.st_mode & 0077))) {
        close(log_fd);
        log_fd = -1;
    }
    if (log_fd >= 0) log_size = (size_t)st.st_size;
}
static void record(const char *event, const char *format, ...) {
    int saved_errno = errno;
    char fields[3000], line[3400];
    va_list args;
    va_start(args, format);
    int n = vsnprintf(fields, sizeof(fields), format, args);
    va_end(args);
    if (n < 0 || (size_t)n >= sizeof(fields)) { errno=saved_errno; return; }
    n = snprintf(line, sizeof(line), "{\"schema\":1,\"monoNs\":%llu,\"wallNs\":%llu,\"pid\":%ld,\"tid\":%ld,\"event\":\"%s\"%s%s}\n",
        (unsigned long long)ns(CLOCK_MONOTONIC), (unsigned long long)ns(CLOCK_REALTIME),
        (long)getpid(), (long)syscall(SYS_gettid), event, fields[0] ? "," : "", fields);
    if(n<0 || (size_t)n>=sizeof(line)) {errno=saved_errno;return;}
    pthread_mutex_lock(&log_lock);
    if (log_fd >= 0 && log_size + (size_t)n > log_limit) {
        close(log_fd);
        char one[1030], two[1030];
        snprintf(one, sizeof(one), "%s.1", log_path);
        snprintf(two, sizeof(two), "%s.2", log_path);
        rename(one, two);
        rename(log_path, one);
        log_fd = open_log();
        log_size = 0;
    }
    if (log_fd >= 0) {
        size_t offset=0;
        while(offset<(size_t)n) {
            ssize_t written=write(log_fd,line+offset,(size_t)n-offset);
            if(written<0 && errno==EINTR)continue;
            if(written<=0)break;
            offset+=(size_t)written;
        }
        log_size+=offset;
    }
    pthread_mutex_unlock(&log_lock);
    errno = saved_errno;
}
static int safe_copy(void *dest, const void *source, size_t size) {
    struct iovec local = {dest,size}, remote = {(void *)source,size};
    return process_vm_readv(getpid(), &local, 1, &remote, 1, 0) == (ssize_t)size;
}
static pthread_once_t ioctl_once = PTHREAD_ONCE_INIT;
static int (*next_ioctl)(int,unsigned long,...);
static void resolve_ioctl(void) { next_ioctl=dlsym(RTLD_NEXT,"ioctl"); }
int ioctl(int fd, unsigned long request, ...) {
    va_list ap;
    va_start(ap,request);
    void *arg = va_arg(ap,void *);
    va_end(ap);
    int before_errno=errno;
    pthread_once(&ioctl_once,resolve_ioctl);
    errno=before_errno;
    int selected = log_fd >= 0 && !in_ioctl && (request == IOCTL_KGSL_GPU_COMMAND || request == IOCTL_KGSL_GPU_AUX_COMMAND || request == IOCTL_KGSL_TIMESTAMP_EVENT || request == IOCTL_KGSL_DRAWCTXT_CREATE || request == IOCTL_KGSL_DRAWCTXT_DESTROY || request == IOCTL_KGSL_DEVICE_WAITTIMESTAMP_CTXTID || request == IOCTL_KGSL_CMDSTREAM_READTIMESTAMP_CTXTID);
    uint64_t call=0, start=0;
    struct kgsl_gpu_command cmd={0};
    struct kgsl_gpu_aux_command aux={0};
    struct kgsl_device_waittimestamp_ctxtid wait={0};
    struct kgsl_cmdstream_readtimestamp_ctxtid readts={0};
    int copied=0;
    if (selected) {
        in_ioctl=1;
        call=atomic_fetch_add(&sequence,1);
        start=ns(CLOCK_MONOTONIC);
        if (request==IOCTL_KGSL_GPU_COMMAND) {
            copied=safe_copy(&cmd,arg,sizeof(cmd));
            record("kgsl_submit_begin","\"call\":%llu,\"vkSubmit\":%llu,\"context\":%u,\"commandCount\":%u,\"syncCount\":%u,\"flags\":%llu,\"argReadable\":%d",(unsigned long long)call,(unsigned long long)submit_id,cmd.context_id,cmd.numcmds,cmd.numsyncs,(unsigned long long)cmd.flags,copied);
            /* Only synchronization headers are read; command/buffer contents are never captured. */
            for (uint32_t i=0; copied && i<cmd.numsyncs && i<16; i++) {
                struct kgsl_command_syncpoint sync={0};
                if (cmd.syncsize < sizeof(sync) || !safe_copy(&sync,(void *)(uintptr_t)(cmd.synclist+(uint64_t)i*cmd.syncsize),sizeof(sync))) break;
                struct kgsl_cmd_syncpoint_timestamp ts={0};
                int have_ts = sync.type==KGSL_CMD_SYNCPOINT_TYPE_TIMESTAMP && sync.size>=sizeof(ts) && safe_copy(&ts,(void *)(uintptr_t)sync.priv,sizeof(ts));
                record("kgsl_dependency","\"call\":%llu,\"type\":%u,\"timestampReadable\":%d,\"waitContext\":%u,\"waitTimestamp\":%u",(unsigned long long)call,sync.type,have_ts,ts.context_id,ts.timestamp);
            }
        } else if (request==IOCTL_KGSL_GPU_AUX_COMMAND) {
            copied=safe_copy(&aux,arg,sizeof(aux));
            record("kgsl_aux_begin","\"call\":%llu,\"vkSubmit\":%llu,\"context\":%u,\"commandCount\":%u,\"syncCount\":%u,\"argReadable\":%d",(unsigned long long)call,(unsigned long long)submit_id,aux.context_id,aux.numcmds,aux.numsyncs,copied);
        } else if (request==IOCTL_KGSL_DEVICE_WAITTIMESTAMP_CTXTID) {
            copied=safe_copy(&wait,arg,sizeof(wait));
            record("kgsl_wait_begin","\"call\":%llu,\"context\":%u,\"timestamp\":%u,\"timeoutMs\":%u,\"argReadable\":%d",(unsigned long long)call,wait.context_id,wait.timestamp,wait.timeout,copied);
        }
    }
    errno=before_errno;
    int result=next_ioctl ? next_ioctl(fd,request,arg) : (int)syscall(SYS_ioctl,fd,request,arg);
    int after_errno=errno;
    if (selected) {
        if (request==IOCTL_KGSL_GPU_COMMAND) {
            copied=safe_copy(&cmd,arg,sizeof(cmd));
            record("kgsl_submit_end","\"call\":%llu,\"vkSubmit\":%llu,\"context\":%u,\"timestamp\":%u,\"result\":%d,\"errno\":%d,\"durationNs\":%llu,\"argReadable\":%d",(unsigned long long)call,(unsigned long long)submit_id,cmd.context_id,cmd.timestamp,result,result<0?after_errno:0,(unsigned long long)(ns(CLOCK_MONOTONIC)-start),copied);
        } else if (request==IOCTL_KGSL_GPU_AUX_COMMAND) {
            copied=safe_copy(&aux,arg,sizeof(aux));
            record("kgsl_aux_end","\"call\":%llu,\"vkSubmit\":%llu,\"context\":%u,\"timestamp\":%u,\"result\":%d,\"errno\":%d,\"argReadable\":%d",(unsigned long long)call,(unsigned long long)submit_id,aux.context_id,aux.timestamp,result,result<0?after_errno:0,copied);
        } else if (request==IOCTL_KGSL_TIMESTAMP_EVENT) {
            struct kgsl_timestamp_event event={0};struct kgsl_timestamp_event_fence fence={.fence_fd=-1};
            copied=safe_copy(&event,arg,sizeof(event));
            int readable=copied && event.type==KGSL_TIMESTAMP_EVENT_FENCE && event.len>=sizeof(fence) && safe_copy(&fence,event.priv,sizeof(fence));
            record("kgsl_fence_export","\"context\":%u,\"timestamp\":%u,\"fd\":%d,\"result\":%d,\"argReadable\":%d",event.context_id,event.timestamp,readable?fence.fence_fd:-1,result,copied);
        } else if (request==IOCTL_KGSL_DEVICE_WAITTIMESTAMP_CTXTID) {
            record("kgsl_wait_end","\"call\":%llu,\"context\":%u,\"timestamp\":%u,\"result\":%d,\"errno\":%d,\"durationNs\":%llu",(unsigned long long)call,wait.context_id,wait.timestamp,result,result<0?after_errno:0,(unsigned long long)(ns(CLOCK_MONOTONIC)-start));
        } else if (request==IOCTL_KGSL_CMDSTREAM_READTIMESTAMP_CTXTID) {
            copied=safe_copy(&readts,arg,sizeof(readts));
            record("kgsl_progress","\"context\":%u,\"timestamp\":%u,\"type\":%u,\"result\":%d,\"argReadable\":%d",readts.context_id,readts.timestamp,readts.type,result,copied);
        } else if (request==IOCTL_KGSL_DRAWCTXT_CREATE) {
            struct kgsl_drawctxt_create ctx={0};
            copied=safe_copy(&ctx,arg,sizeof(ctx));
            record("kgsl_context_create","\"context\":%u,\"flags\":%u,\"result\":%d,\"argReadable\":%d",ctx.drawctxt_id,ctx.flags,result,copied);
        } else record("kgsl_context_destroy","\"result\":%d",result);
        in_ioctl=0;
    }
    errno=after_errno;
    return result;
}

/* Loader dispatch keys are internal only; logs use generated IDs, never raw addresses. */
#define MAX_INSTANCES 16
#define MAX_DEVICES 32
#define MAX_COMMANDS 4096
struct instance_state { void *key; VkInstance instance; PFN_vkGetInstanceProcAddr gipa; PFN_GetPhysicalDeviceProcAddr pgpa; };
struct device_state { void *key; VkDevice device; PFN_vkGetDeviceProcAddr gdpa; uint64_t id; };
struct command_state { VkCommandBuffer command; void *device_key; uint64_t id; unsigned draw,dispatch,copy,query,barrier; };
static struct instance_state instances[MAX_INSTANCES];
static struct device_state devices[MAX_DEVICES];
static struct command_state commands[MAX_COMMANDS];
static void *key(const void *object) { return object ? *(void *const *)object : NULL; }
static struct instance_state instance_for(const void *object) {
    struct instance_state result={0}; void *k=key(object);
    pthread_mutex_lock(&state_lock);
    for (unsigned i=0;i<MAX_INSTANCES;i++) if (instances[i].key==k) { result=instances[i]; break; }
    pthread_mutex_unlock(&state_lock); return result;
}
static struct device_state device_for(const void *object) {
    struct device_state result={0}; void *k=key(object);
    pthread_mutex_lock(&state_lock);
    for (unsigned i=0;i<MAX_DEVICES;i++) if (devices[i].key==k) { result=devices[i]; break; }
    pthread_mutex_unlock(&state_lock); return result;
}
static uint64_t command_count(VkCommandBuffer cb,int what) {
    uint64_t id=0;
    pthread_mutex_lock(&state_lock);
    for (unsigned i=0;i<MAX_COMMANDS;i++) if (commands[i].command==cb) {
        struct command_state *c=&commands[i]; id=c->id;
        if (what==1)c->draw++; if(what==2)c->dispatch++; if(what==3)c->copy++; if(what==4)c->query++; if(what==5)c->barrier++;
        break;
    }
    pthread_mutex_unlock(&state_lock); return id;
}
static VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL trace_gipa(VkInstance,const char*);
static VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL trace_gdpa(VkDevice,const char*);
static PFN_vkVoidFunction VKAPI_CALL trace_pgpa(VkInstance,const char*);
static VkResult VKAPI_CALL create_instance(const VkInstanceCreateInfo *ci,const VkAllocationCallbacks *alloc,VkInstance *instance) {
    VkLayerInstanceCreateInfo *chain=(void *)ci->pNext;
    while (chain && !(chain->sType==VK_STRUCTURE_TYPE_LOADER_INSTANCE_CREATE_INFO && chain->function==VK_LAYER_LINK_INFO)) chain=(void *)chain->pNext;
    if (!chain || !chain->u.pLayerInfo) return VK_ERROR_INITIALIZATION_FAILED;
    PFN_vkGetInstanceProcAddr next=chain->u.pLayerInfo->pfnNextGetInstanceProcAddr;
    PFN_GetPhysicalDeviceProcAddr pgpa=chain->u.pLayerInfo->pfnNextGetPhysicalDeviceProcAddr;
    PFN_vkCreateInstance fn=(PFN_vkCreateInstance)next(VK_NULL_HANDLE,"vkCreateInstance");
    chain->u.pLayerInfo=chain->u.pLayerInfo->pNext;
    VkResult r=fn(ci,alloc,instance);
    if(r==VK_SUCCESS) {
        int added=0;
        pthread_mutex_lock(&state_lock);
        for(unsigned i=0;i<MAX_INSTANCES;i++) if(!instances[i].key) { instances[i]=(struct instance_state){key(*instance),*instance,next,pgpa}; added=1; break; }
        pthread_mutex_unlock(&state_lock);
        if(!added) { ((PFN_vkDestroyInstance)next(*instance,"vkDestroyInstance"))(*instance,alloc); return VK_ERROR_OUT_OF_HOST_MEMORY; }
    }
    record("vulkan_instance","\"result\":%d",r); return r;
}
static void VKAPI_CALL destroy_instance(VkInstance instance,const VkAllocationCallbacks *alloc) {
    struct instance_state s=instance_for(instance);
    PFN_vkDestroyInstance fn=(PFN_vkDestroyInstance)s.gipa(instance,"vkDestroyInstance");
    pthread_mutex_lock(&state_lock);
    for(unsigned i=0;i<MAX_INSTANCES;i++) if(instances[i].key==s.key) instances[i]=(struct instance_state){0};
    pthread_mutex_unlock(&state_lock); fn(instance,alloc);
}
static VkResult VKAPI_CALL create_device(VkPhysicalDevice physical,const VkDeviceCreateInfo *ci,const VkAllocationCallbacks *alloc,VkDevice *device) {
    VkLayerDeviceCreateInfo *chain=(void *)ci->pNext;
    while(chain && !(chain->sType==VK_STRUCTURE_TYPE_LOADER_DEVICE_CREATE_INFO && chain->function==VK_LAYER_LINK_INFO))chain=(void *)chain->pNext;
    if(!chain || !chain->u.pLayerInfo)return VK_ERROR_INITIALIZATION_FAILED;
    PFN_vkGetInstanceProcAddr next=chain->u.pLayerInfo->pfnNextGetInstanceProcAddr;
    PFN_vkGetDeviceProcAddr gdpa=chain->u.pLayerInfo->pfnNextGetDeviceProcAddr;
    struct instance_state ins=instance_for(physical);
    PFN_vkCreateDevice fn=(PFN_vkCreateDevice)next(ins.instance,"vkCreateDevice");
    chain->u.pLayerInfo=chain->u.pLayerInfo->pNext;
    VkResult r=fn(physical,ci,alloc,device);
    if(r==VK_SUCCESS) {
        int added=0;
        pthread_mutex_lock(&state_lock);
        for(unsigned i=0;i<MAX_DEVICES;i++) if(!devices[i].key) { devices[i]=(struct device_state){key(*device),*device,gdpa,atomic_fetch_add(&sequence,1)}; added=1; break; }
        pthread_mutex_unlock(&state_lock);
        if(!added) { ((PFN_vkDestroyDevice)gdpa(*device,"vkDestroyDevice"))(*device,alloc); return VK_ERROR_OUT_OF_HOST_MEMORY; }
    }
    record("vulkan_device","\"result\":%d",r); return r;
}
static void VKAPI_CALL destroy_device(VkDevice device,const VkAllocationCallbacks *alloc) {
    struct device_state s=device_for(device);
    PFN_vkDestroyDevice fn=(PFN_vkDestroyDevice)s.gdpa(device,"vkDestroyDevice");
    pthread_mutex_lock(&state_lock);
    for(unsigned i=0;i<MAX_DEVICES;i++) if(devices[i].key==s.key)devices[i]=(struct device_state){0};
    for(unsigned i=0;i<MAX_COMMANDS;i++)if(commands[i].device_key==s.key)commands[i]=(struct command_state){0};
    pthread_mutex_unlock(&state_lock); fn(device,alloc);
}
#define NEXT(object,name) struct device_state s=device_for(object); PFN_vk##name fn=(PFN_vk##name)s.gdpa(s.device,"vk" #name)
static VkResult VKAPI_CALL begin_command(VkCommandBuffer cb,const VkCommandBufferBeginInfo *bi) {
    NEXT(cb,BeginCommandBuffer); VkResult r=fn(cb,bi);
    if(r==VK_SUCCESS) {
        uint64_t id=0;
        pthread_mutex_lock(&state_lock);
        unsigned slot=MAX_COMMANDS;
        for(unsigned i=0;i<MAX_COMMANDS;i++) if(commands[i].command==cb) {slot=i;break;}
        if(slot==MAX_COMMANDS)for(unsigned i=0;i<MAX_COMMANDS;i++)if(!commands[i].command){slot=i;break;}
        if(slot<MAX_COMMANDS) {id=atomic_fetch_add(&sequence,1); commands[slot]=(struct command_state){.command=cb,.device_key=s.key,.id=id};}
        pthread_mutex_unlock(&state_lock);
        record("command_begin","\"command\":%llu,\"tracked\":%d",(unsigned long long)id,id!=0);
    }
    return r;
}
static VkResult VKAPI_CALL end_command(VkCommandBuffer cb) {
    NEXT(cb,EndCommandBuffer); VkResult r=fn(cb); struct command_state c={0};
    pthread_mutex_lock(&state_lock);
    for(unsigned i=0;i<MAX_COMMANDS;i++)if(commands[i].command==cb){c=commands[i];break;}
    pthread_mutex_unlock(&state_lock);
    record("command_end","\"command\":%llu,\"draw\":%u,\"dispatch\":%u,\"copy\":%u,\"query\":%u,\"barrier\":%u,\"result\":%d",(unsigned long long)c.id,c.draw,c.dispatch,c.copy,c.query,c.barrier,r);
    return r;
}
static void VKAPI_CALL free_commands(VkDevice dev,VkCommandPool pool,uint32_t count,const VkCommandBuffer *cb) {
    NEXT(dev,FreeCommandBuffers);
    pthread_mutex_lock(&state_lock);
    for(unsigned j=0;j<count;j++)for(unsigned i=0;i<MAX_COMMANDS;i++)if(commands[i].command==cb[j])commands[i]=(struct command_state){0};
    pthread_mutex_unlock(&state_lock); fn(dev,pool,count,cb);
}
static void VKAPI_CALL draw(VkCommandBuffer cb,uint32_t a,uint32_t b,uint32_t c,uint32_t d) {NEXT(cb,CmdDraw);command_count(cb,1);fn(cb,a,b,c,d);}
static void VKAPI_CALL draw_indexed(VkCommandBuffer cb,uint32_t a,uint32_t b,uint32_t c,int32_t d,uint32_t e) {NEXT(cb,CmdDrawIndexed);command_count(cb,1);fn(cb,a,b,c,d,e);}
static void VKAPI_CALL dispatch(VkCommandBuffer cb,uint32_t a,uint32_t b,uint32_t c) {NEXT(cb,CmdDispatch);command_count(cb,2);fn(cb,a,b,c);}
static void VKAPI_CALL dispatch_indirect(VkCommandBuffer cb,VkBuffer buffer,VkDeviceSize offset) {NEXT(cb,CmdDispatchIndirect);command_count(cb,2);fn(cb,buffer,offset);}
static void VKAPI_CALL draw_indirect(VkCommandBuffer cb,VkBuffer buffer,VkDeviceSize offset,uint32_t count,uint32_t stride) {NEXT(cb,CmdDrawIndirect);command_count(cb,1);fn(cb,buffer,offset,count,stride);}
static void VKAPI_CALL draw_indexed_indirect(VkCommandBuffer cb,VkBuffer buffer,VkDeviceSize offset,uint32_t count,uint32_t stride) {NEXT(cb,CmdDrawIndexedIndirect);command_count(cb,1);fn(cb,buffer,offset,count,stride);}
static void VKAPI_CALL execute_commands(VkCommandBuffer cb,uint32_t count,const VkCommandBuffer *children) {
    NEXT(cb,CmdExecuteCommands);
    for(uint32_t i=0;i<count;i++)record("command_child","\"parent\":%llu,\"child\":%llu",(unsigned long long)command_count(cb,0),(unsigned long long)command_count(children[i],0));
    fn(cb,count,children);
}
static void VKAPI_CALL begin_query(VkCommandBuffer cb,VkQueryPool pool,uint32_t query,VkQueryControlFlags flags) {NEXT(cb,CmdBeginQuery);command_count(cb,4);fn(cb,pool,query,flags);}
static void VKAPI_CALL copy_image_buffer(VkCommandBuffer cb,VkImage image,VkImageLayout layout,VkBuffer buffer,uint32_t count,const VkBufferImageCopy *regions) {NEXT(cb,CmdCopyImageToBuffer);command_count(cb,3);fn(cb,image,layout,buffer,count,regions);}
static void VKAPI_CALL barrier(VkCommandBuffer cb,VkPipelineStageFlags src,VkPipelineStageFlags dst,VkDependencyFlags flags,uint32_t mc,const VkMemoryBarrier *m,uint32_t bc,const VkBufferMemoryBarrier *b,uint32_t ic,const VkImageMemoryBarrier *i) {NEXT(cb,CmdPipelineBarrier);command_count(cb,5);fn(cb,src,dst,flags,mc,m,bc,b,ic,i);}
static void VKAPI_CALL barrier2(VkCommandBuffer cb,const VkDependencyInfo *info) {NEXT(cb,CmdPipelineBarrier2);command_count(cb,5);fn(cb,info);}
static void VKAPI_CALL barrier2_khr(VkCommandBuffer cb,const VkDependencyInfo *info) {NEXT(cb,CmdPipelineBarrier2KHR);command_count(cb,5);fn(cb,info);}
static VkResult VKAPI_CALL query_results(VkDevice dev,VkQueryPool pool,uint32_t first,uint32_t count,size_t size,void *data,VkDeviceSize stride,VkQueryResultFlags flags) {
    NEXT(dev,GetQueryPoolResults);uint64_t id=atomic_fetch_add(&sequence,1),start=ns(CLOCK_MONOTONIC);
    record("vulkan_query_begin","\"call\":%llu,\"queries\":%u,\"flags\":%u",(unsigned long long)id,count,flags);
    VkResult r=fn(dev,pool,first,count,size,data,stride,flags);
    record("vulkan_query_end","\"call\":%llu,\"result\":%d,\"durationNs\":%llu",(unsigned long long)id,r,(unsigned long long)(ns(CLOCK_MONOTONIC)-start));return r;
}
static VkResult VKAPI_CALL queue_idle(VkQueue queue) {
    NEXT(queue,QueueWaitIdle);uint64_t id=atomic_fetch_add(&sequence,1),start=ns(CLOCK_MONOTONIC);
    record("vulkan_idle_begin","\"call\":%llu,\"queue\":true",(unsigned long long)id);
    VkResult r=fn(queue);record("vulkan_idle_end","\"call\":%llu,\"result\":%d,\"durationNs\":%llu",(unsigned long long)id,r,(unsigned long long)(ns(CLOCK_MONOTONIC)-start));return r;
}
static VkResult VKAPI_CALL device_idle(VkDevice device) {
    NEXT(device,DeviceWaitIdle);uint64_t id=atomic_fetch_add(&sequence,1),start=ns(CLOCK_MONOTONIC);
    record("vulkan_idle_begin","\"call\":%llu,\"queue\":false",(unsigned long long)id);
    VkResult r=fn(device);record("vulkan_idle_end","\"call\":%llu,\"result\":%d,\"durationNs\":%llu",(unsigned long long)id,r,(unsigned long long)(ns(CLOCK_MONOTONIC)-start));return r;
}
static VkResult VKAPI_CALL submit(VkQueue queue,uint32_t count,const VkSubmitInfo *info,VkFence fence) {
    NEXT(queue,QueueSubmit); uint64_t previous=submit_id; submit_id=atomic_fetch_add(&sequence,1); uint64_t start=ns(CLOCK_MONOTONIC);
    record("vulkan_submit_begin","\"submit\":%llu,\"device\":%llu,\"batches\":%u",(unsigned long long)submit_id,(unsigned long long)s.id,count);
    for(unsigned j=0;j<count;j++) {
        record("vulkan_submit_batch","\"submit\":%llu,\"batch\":%u,\"commands\":%u,\"waits\":%u,\"signals\":%u",(unsigned long long)submit_id,j,info[j].commandBufferCount,info[j].waitSemaphoreCount,info[j].signalSemaphoreCount);
        for(unsigned k=0;k<info[j].commandBufferCount;k++)record("vulkan_submit_command","\"submit\":%llu,\"command\":%llu",(unsigned long long)submit_id,(unsigned long long)command_count(info[j].pCommandBuffers[k],0));
    }
    VkResult r=fn(queue,count,info,fence);
    record("vulkan_submit_end","\"submit\":%llu,\"result\":%d,\"durationNs\":%llu",(unsigned long long)submit_id,r,(unsigned long long)(ns(CLOCK_MONOTONIC)-start));submit_id=previous;return r;
}
static VkResult submit2_common(VkQueue queue,uint32_t count,const VkSubmitInfo2 *info,VkFence fence,const char *name) {
    struct device_state s=device_for(queue); PFN_vkQueueSubmit2 fn=(PFN_vkQueueSubmit2)s.gdpa(s.device,name);
    uint64_t previous=submit_id;submit_id=atomic_fetch_add(&sequence,1);uint64_t start=ns(CLOCK_MONOTONIC);
    record("vulkan_submit_begin","\"submit\":%llu,\"device\":%llu,\"batches\":%u,\"api2\":1",(unsigned long long)submit_id,(unsigned long long)s.id,count);
    for(unsigned j=0;j<count;j++) {
        record("vulkan_submit_batch","\"submit\":%llu,\"batch\":%u,\"commands\":%u,\"waits\":%u,\"signals\":%u",(unsigned long long)submit_id,j,info[j].commandBufferInfoCount,info[j].waitSemaphoreInfoCount,info[j].signalSemaphoreInfoCount);
        for(unsigned k=0;k<info[j].commandBufferInfoCount;k++)record("vulkan_submit_command","\"submit\":%llu,\"command\":%llu",(unsigned long long)submit_id,(unsigned long long)command_count(info[j].pCommandBufferInfos[k].commandBuffer,0));
    }
    VkResult r=fn(queue,count,info,fence);record("vulkan_submit_end","\"submit\":%llu,\"result\":%d,\"durationNs\":%llu",(unsigned long long)submit_id,r,(unsigned long long)(ns(CLOCK_MONOTONIC)-start));submit_id=previous;return r;
}
static VkResult VKAPI_CALL submit2(VkQueue q,uint32_t n,const VkSubmitInfo2 *i,VkFence f){return submit2_common(q,n,i,f,"vkQueueSubmit2");}
static VkResult VKAPI_CALL submit2_khr(VkQueue q,uint32_t n,const VkSubmitInfo2 *i,VkFence f){return submit2_common(q,n,i,f,"vkQueueSubmit2KHR");}
static VkResult VKAPI_CALL wait_fences(VkDevice dev,uint32_t count,const VkFence *f,VkBool32 all,uint64_t timeout) {
    NEXT(dev,WaitForFences);uint64_t id=atomic_fetch_add(&sequence,1),start=ns(CLOCK_MONOTONIC);
    record("vulkan_wait_begin","\"call\":%llu,\"count\":%u,\"timeoutNs\":%llu",(unsigned long long)id,count,(unsigned long long)timeout);
    VkResult r=fn(dev,count,f,all,timeout);record("vulkan_wait_end","\"call\":%llu,\"result\":%d,\"durationNs\":%llu",(unsigned long long)id,r,(unsigned long long)(ns(CLOCK_MONOTONIC)-start));return r;
}
static PFN_vkVoidFunction intercept(const char *name) {
#define MATCH(n,f) if(!strcmp(name,"vk" #n))return (PFN_vkVoidFunction)f
    MATCH(GetInstanceProcAddr,trace_gipa);MATCH(GetDeviceProcAddr,trace_gdpa);
    MATCH(CreateInstance,create_instance);MATCH(DestroyInstance,destroy_instance);MATCH(CreateDevice,create_device);MATCH(DestroyDevice,destroy_device);
    MATCH(BeginCommandBuffer,begin_command);MATCH(EndCommandBuffer,end_command);MATCH(FreeCommandBuffers,free_commands);
    MATCH(CmdDraw,draw);MATCH(CmdDrawIndexed,draw_indexed);MATCH(CmdDispatch,dispatch);MATCH(CmdDispatchIndirect,dispatch_indirect);MATCH(CmdBeginQuery,begin_query);MATCH(CmdCopyImageToBuffer,copy_image_buffer);MATCH(CmdPipelineBarrier,barrier);MATCH(CmdPipelineBarrier2,barrier2);MATCH(CmdPipelineBarrier2KHR,barrier2_khr);
    MATCH(CmdDrawIndirect,draw_indirect);MATCH(CmdDrawIndexedIndirect,draw_indexed_indirect);MATCH(CmdExecuteCommands,execute_commands);
    MATCH(QueueSubmit,submit);MATCH(QueueSubmit2,submit2);MATCH(QueueSubmit2KHR,submit2_khr);MATCH(WaitForFences,wait_fences);
    MATCH(GetQueryPoolResults,query_results);MATCH(QueueWaitIdle,queue_idle);MATCH(DeviceWaitIdle,device_idle);
#undef MATCH
    return NULL;
}
static VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL trace_gipa(VkInstance instance,const char *name) {
    if(!name)return NULL;
    if(!strcmp(name,"vkCreateInstance"))return (PFN_vkVoidFunction)create_instance;
    if(!strcmp(name,"vkGetInstanceProcAddr"))return (PFN_vkVoidFunction)trace_gipa;
    if(!strcmp(name,"vk_layerGetPhysicalDeviceProcAddr"))return (PFN_vkVoidFunction)trace_pgpa;
    if(!instance)return (!strcmp(name,"vkCreateInstance") || !strcmp(name,"vkGetInstanceProcAddr")) ? intercept(name) : NULL;
    struct instance_state s=instance_for(instance);
    PFN_vkVoidFunction next=s.gipa ? s.gipa(instance,name) : NULL;
    PFN_vkVoidFunction own=intercept(name);
    return next && own ? own : next;
}
static PFN_vkVoidFunction VKAPI_CALL trace_pgpa(VkInstance instance,const char *name) {
    if(!instance || !name)return NULL;
    struct instance_state s=instance_for(instance);
    return s.pgpa ? s.pgpa(instance,name) : NULL;
}
static VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL trace_gdpa(VkDevice device,const char *name) {
    if(!name || !device)return NULL;
    struct device_state s=device_for(device);
    PFN_vkVoidFunction next=s.gdpa ? s.gdpa(device,name) : NULL;
    PFN_vkVoidFunction own=intercept(name);
    return next && own ? own : next;
}
VKAPI_ATTR VkResult VKAPI_CALL vkNegotiateLoaderLayerInterfaceVersion(VkNegotiateLayerInterface *v) {
    if(!v || v->loaderLayerInterfaceVersion<2)return VK_ERROR_INITIALIZATION_FAILED;
    v->loaderLayerInterfaceVersion=2;
    v->pfnGetInstanceProcAddr=trace_gipa;v->pfnGetDeviceProcAddr=trace_gdpa;v->pfnGetPhysicalDeviceProcAddr=trace_pgpa;
    return VK_SUCCESS;
}
