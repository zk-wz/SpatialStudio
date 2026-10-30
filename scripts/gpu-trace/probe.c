#define VK_NO_PROTOTYPES
#include <vulkan/vulkan_core.h>
#include <dlfcn.h>
#include <stdio.h>
#include <sys/stat.h>
int main(int argc,char **argv) {
    if(argc!=2)return 2;
    umask(077);
    FILE *out=fopen(argv[1],"w");
    if(!out)return 3;
    void *loader=dlopen("libvulkan.so.1",RTLD_NOW|RTLD_LOCAL);
    PFN_vkGetInstanceProcAddr gipa=loader?(PFN_vkGetInstanceProcAddr)dlsym(loader,"vkGetInstanceProcAddr"):NULL;
    if(!gipa){fputs("{\"loader\":false}\n",out);fclose(out);return 4;}
    PFN_vkCreateInstance create=(PFN_vkCreateInstance)gipa(VK_NULL_HANDLE,"vkCreateInstance");
    VkApplicationInfo app={.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO,.pApplicationName="metadata-layer-probe",.apiVersion=VK_API_VERSION_1_0};
    VkInstanceCreateInfo ci={.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO,.pApplicationInfo=&app};
    VkInstance instance=VK_NULL_HANDLE;
    VkResult result=create(&ci,NULL,&instance);
    fprintf(out,"{\"instanceResult\":%d",result);
    if(result==VK_SUCCESS) {
        PFN_vkEnumeratePhysicalDevices enumerate=(PFN_vkEnumeratePhysicalDevices)gipa(instance,"vkEnumeratePhysicalDevices");
        uint32_t count=0;VkResult er=enumerate(instance,&count,NULL);
        fprintf(out,",\"enumerateResult\":%d,\"physicalDevices\":%u",er,count);
        PFN_vkDestroyInstance destroy=(PFN_vkDestroyInstance)gipa(instance,"vkDestroyInstance");
        destroy(instance,NULL);
    }
    fputs("}\n",out);fclose(out);dlclose(loader);return result==VK_SUCCESS?0:5;
}
