/* Exercises the real layer chain with a deterministic next driver, without a GPU. */
#include "trace.c"
#include <assert.h>
static int instance_key,device_key;
static struct { void *dispatch; } fake_instance={&instance_key},fake_device={&device_key},fake_command={&device_key};
static unsigned draw_calls,submit_calls,wait_calls,free_calls,destroy_calls;
static VkResult VKAPI_CALL mock_begin(VkCommandBuffer cb,const VkCommandBufferBeginInfo *bi){assert(cb==(VkCommandBuffer)&fake_command && bi->flags==17);return VK_SUCCESS;}
static VkResult VKAPI_CALL mock_end(VkCommandBuffer cb){assert(cb==(VkCommandBuffer)&fake_command);return VK_SUCCESS;}
static void VKAPI_CALL mock_draw(VkCommandBuffer cb,uint32_t a,uint32_t b,uint32_t c,uint32_t d){assert(cb==(VkCommandBuffer)&fake_command && a==3 && b==2 && c==1 && d==0);draw_calls++;}
static VkResult VKAPI_CALL mock_submit(VkQueue q,uint32_t n,const VkSubmitInfo *info,VkFence f){assert(q==(VkQueue)&fake_device && n==1 && info->commandBufferCount==1 && !f);submit_calls++;errno=EAGAIN;return VK_ERROR_DEVICE_LOST;}
static VkResult VKAPI_CALL mock_wait(VkDevice d,uint32_t n,const VkFence *f,VkBool32 all,uint64_t timeout){assert(d==(VkDevice)&fake_device && !n && !f && all==VK_TRUE && timeout==123456789);wait_calls++;return VK_TIMEOUT;}
static void VKAPI_CALL mock_free(VkDevice d,VkCommandPool p,uint32_t n,const VkCommandBuffer *cb){assert(d==(VkDevice)&fake_device && !p && n==1 && *cb==(VkCommandBuffer)&fake_command);free_calls++;}
static void VKAPI_CALL mock_destroy_device(VkDevice d,const VkAllocationCallbacks *a){assert(d==(VkDevice)&fake_device && !a);destroy_calls++;}
static void VKAPI_CALL mock_destroy_instance(VkInstance i,const VkAllocationCallbacks *a){assert(i==(VkInstance)&fake_instance && !a);destroy_calls++;}
static VkResult VKAPI_CALL mock_create_device(VkPhysicalDevice p,const VkDeviceCreateInfo *i,const VkAllocationCallbacks *a,VkDevice *d){assert(p==(VkPhysicalDevice)&fake_instance && !a && i);*d=(VkDevice)&fake_device;return VK_SUCCESS;}
static VkResult VKAPI_CALL mock_create_instance(const VkInstanceCreateInfo *i,const VkAllocationCallbacks *a,VkInstance *v){assert(i && !a);*v=(VkInstance)&fake_instance;return VK_SUCCESS;}
static PFN_vkVoidFunction VKAPI_CALL mock_gdpa(VkDevice device,const char *name){
    assert(device==(VkDevice)&fake_device);
#define F(n,f) if(!strcmp(name,"vk" #n))return (PFN_vkVoidFunction)f
    F(BeginCommandBuffer,mock_begin);F(EndCommandBuffer,mock_end);F(CmdDraw,mock_draw);F(QueueSubmit,mock_submit);F(WaitForFences,mock_wait);F(FreeCommandBuffers,mock_free);F(DestroyDevice,mock_destroy_device);
#undef F
    return NULL;
}
static PFN_vkVoidFunction VKAPI_CALL mock_gipa(VkInstance instance,const char *name){
    (void)instance;
    if(!strcmp(name,"vkCreateInstance"))return(PFN_vkVoidFunction)mock_create_instance;
    if(!strcmp(name,"vkDestroyInstance"))return(PFN_vkVoidFunction)mock_destroy_instance;
    if(!strcmp(name,"vkCreateDevice"))return(PFN_vkVoidFunction)mock_create_device;
    return NULL;
}
static int mock_ioctl(int fd,unsigned long req,...) {
    assert(fd==42 && req==IOCTL_KGSL_GPU_COMMAND);
    va_list args;va_start(args,req);struct kgsl_gpu_command *c=va_arg(args,void*);va_end(args);
    assert(c->context_id==71 && c->numcmds==3);
    c->timestamp=2235;errno=EIO;return -1;
}
int main(int argc,char **argv){
    if(argc==2 && !strcmp(argv[1],"rotate")) {
        for(unsigned i=0;i<100000;i++)record("rotation_test","\"index\":%u,\"padding\":\"abcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyz\"",i);
        record("rotation_final","\"complete\":true");return 0;
    }
    VkNegotiateLayerInterface n={.loaderLayerInterfaceVersion=2};assert(vkNegotiateLoaderLayerInterfaceVersion(&n)==VK_SUCCESS && n.loaderLayerInterfaceVersion==2 && n.pfnGetPhysicalDeviceProcAddr);
    assert(trace_gipa((VkInstance)&fake_instance,"vkCreateInstance")==(PFN_vkVoidFunction)create_instance);
    assert(!trace_gipa(VK_NULL_HANDLE,"vkCmdDraw"));
    VkLayerInstanceLink link={.pfnNextGetInstanceProcAddr=mock_gipa};
    VkLayerInstanceCreateInfo chain={.sType=VK_STRUCTURE_TYPE_LOADER_INSTANCE_CREATE_INFO,.function=VK_LAYER_LINK_INFO,.u.pLayerInfo=&link};
    VkInstanceCreateInfo ci={.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO,.pNext=&chain};VkInstance ins;
    assert(create_instance(&ci,NULL,&ins)==VK_SUCCESS && chain.u.pLayerInfo==NULL);
    VkLayerDeviceLink dl={.pfnNextGetInstanceProcAddr=mock_gipa,.pfnNextGetDeviceProcAddr=mock_gdpa};
    VkLayerDeviceCreateInfo dc={.sType=VK_STRUCTURE_TYPE_LOADER_DEVICE_CREATE_INFO,.function=VK_LAYER_LINK_INFO,.u.pLayerInfo=&dl};
    VkDeviceCreateInfo dci={.sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,.pNext=&dc};VkDevice dev;
    assert(create_device((VkPhysicalDevice)ins,&dci,NULL,&dev)==VK_SUCCESS && !dc.u.pLayerInfo);
    assert(trace_gdpa(dev,"vkCmdDraw")== (PFN_vkVoidFunction)draw);
    assert(!trace_gdpa(dev,"vkCmdDispatch")); /* Preserve unavailable downstream entry. */
    VkCommandBuffer cb=(VkCommandBuffer)&fake_command;VkCommandBufferBeginInfo bi={.flags=17};
    assert(begin_command(cb,&bi)==VK_SUCCESS);draw(cb,3,2,1,0);draw(cb,3,2,1,0);assert(end_command(cb)==VK_SUCCESS);
    VkSubmitInfo si={.commandBufferCount=1,.pCommandBuffers=&cb};assert(submit((VkQueue)&fake_device,1,&si,VK_NULL_HANDLE)==VK_ERROR_DEVICE_LOST && errno==EAGAIN);
    assert(wait_fences(dev,0,NULL,VK_TRUE,123456789)==VK_TIMEOUT);
    free_commands(dev,VK_NULL_HANDLE,1,&cb);assert(command_count(cb,0)==0);
    assert(ioctl(-1,IOCTL_KGSL_GPU_COMMAND,(void*)1)==-1 && errno==EBADF);
    next_ioctl=mock_ioctl;struct kgsl_gpu_command command={.context_id=71,.numcmds=3};
    assert(ioctl(42,IOCTL_KGSL_GPU_COMMAND,&command)==-1 && errno==EIO && command.timestamp==2235);
    destroy_device(dev,NULL);destroy_instance(ins,NULL);
    assert(draw_calls==2 && submit_calls==1 && wait_calls==1 && free_calls==1 && destroy_calls==2);
    puts("TRACE_FORWARDING_OK");return 0;
}
