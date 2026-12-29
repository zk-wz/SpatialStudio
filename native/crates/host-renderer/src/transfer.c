// Android-only copy path for linear Wayland dma-bufs. One transfer queue
// per compositor, one command buffer and one reusable image per allocation.
#define VK_USE_PLATFORM_ANDROID_KHR 1
#include <android/hardware_buffer.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <GLES2/gl2ext.h>
#include <vulkan/vulkan.h>
#include <fcntl.h>
#include <stdbool.h>
#include <stdlib.h>
#include <sys/stat.h>
#include <unistd.h>

#define DMA VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT
#define AHB VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID
#define SYNC_FD VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT
#define SRC VK_BUFFER_USAGE_TRANSFER_SRC_BIT
#define TRY(expr) do { if ((expr) != VK_SUCCESS) goto fail; } while (0)

typedef struct {
    VkInstance instance;
    VkDevice dev;
    VkQueue queue;
    VkCommandPool pool;
    uint32_t family;
    VkPhysicalDeviceMemoryProperties memory;
    PFN_vkGetMemoryFdPropertiesKHR fd_info;
    PFN_vkGetAndroidHardwareBufferPropertiesANDROID ahb_info;
    PFN_vkGetSemaphoreFdKHR export_fd;
    PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC native_buffer;
    PFNGLEGLIMAGETARGETTEXTURE2DOESPROC bind_image;
} Transfer;

typedef struct {
    Transfer *owner;
    VkBuffer source, tail;
    VkImage image;
    VkDeviceMemory source_mem, tail_mem, image_mem;
    VkCommandBuffer cmd;
    VkSemaphore semaphore;
    VkFence fence;
    uint32_t width, height, stride, rows, tail_bytes;
} Slot;

void ss_transfer_destroy(Transfer *t) {
    if (t->pool) vkDestroyCommandPool(t->dev, t->pool, NULL);
    if (t->dev) vkDestroyDevice(t->dev, NULL);
    if (t->instance) vkDestroyInstance(t->instance, NULL);
    free(t);
}

Transfer *ss_transfer_create(void) {
    Transfer *t = calloc(1, sizeof *t);
    if (!t) return NULL;
    t->native_buffer = (PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC)eglGetProcAddress("eglGetNativeClientBufferANDROID");
    t->bind_image = (PFNGLEGLIMAGETARGETTEXTURE2DOESPROC)eglGetProcAddress("glEGLImageTargetTexture2DOES");
    if (!t->native_buffer || !t->bind_image) goto fail;
    VkApplicationInfo app = { .sType = VK_STRUCTURE_TYPE_APPLICATION_INFO, .apiVersion = VK_API_VERSION_1_1 };
    VkInstanceCreateInfo ic = { .sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, .pApplicationInfo = &app };
    TRY(vkCreateInstance(&ic, NULL, &t->instance));
    uint32_t count = 1;
    VkPhysicalDevice gpu;
    VkResult result = vkEnumeratePhysicalDevices(t->instance, &count, &gpu);
    if (!count || (result != VK_SUCCESS && result != VK_INCOMPLETE)) goto fail;
    vkGetPhysicalDeviceMemoryProperties(gpu, &t->memory);
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, NULL);
    {
        VkQueueFamilyProperties queues[count];
        vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, queues);
        while (t->family < count && !(queues[t->family].queueFlags & VK_QUEUE_GRAPHICS_BIT)) t->family++;
        if (t->family == count) goto fail;
    }
    const char *extensions[] = {
        "VK_KHR_external_memory_fd", "VK_EXT_external_memory_dma_buf", "VK_EXT_queue_family_foreign",
        "VK_ANDROID_external_memory_android_hardware_buffer", "VK_KHR_external_semaphore_fd",
    };
    float priority = 1;
    VkDeviceQueueCreateInfo qc = { .sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,
        .queueFamilyIndex = t->family, .queueCount = 1, .pQueuePriorities = &priority };
    VkDeviceCreateInfo dc = { .sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO, .queueCreateInfoCount = 1,
        .pQueueCreateInfos = &qc, .enabledExtensionCount = sizeof extensions / sizeof *extensions,
        .ppEnabledExtensionNames = extensions };
    TRY(vkCreateDevice(gpu, &dc, NULL, &t->dev));
    t->fd_info = (PFN_vkGetMemoryFdPropertiesKHR)vkGetDeviceProcAddr(t->dev, "vkGetMemoryFdPropertiesKHR");
    t->ahb_info = (PFN_vkGetAndroidHardwareBufferPropertiesANDROID)vkGetDeviceProcAddr(t->dev, "vkGetAndroidHardwareBufferPropertiesANDROID");
    t->export_fd = (PFN_vkGetSemaphoreFdKHR)vkGetDeviceProcAddr(t->dev, "vkGetSemaphoreFdKHR");
    if (!t->fd_info || !t->ahb_info || !t->export_fd) goto fail;
    vkGetDeviceQueue(t->dev, t->family, 0, &t->queue);
    VkCommandPoolCreateInfo pc = { .sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,
        .queueFamilyIndex = t->family, .flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT };
    TRY(vkCreateCommandPool(t->dev, &pc, NULL, &t->pool));
    return t;
fail:
    ss_transfer_destroy(t);
    return NULL;
}

void ss_slot_destroy(Slot *s) {
    Transfer *t = s->owner;
    if (s->cmd) vkFreeCommandBuffers(t->dev, t->pool, 1, &s->cmd);
    vkDestroyFence(t->dev, s->fence, NULL);
    vkDestroySemaphore(t->dev, s->semaphore, NULL);
    vkDestroyBuffer(t->dev, s->source, NULL);
    vkDestroyBuffer(t->dev, s->tail, NULL);
    vkDestroyImage(t->dev, s->image, NULL);
    vkFreeMemory(t->dev, s->source_mem, NULL);
    vkFreeMemory(t->dev, s->tail_mem, NULL);
    vkFreeMemory(t->dev, s->image_mem, NULL);
    free(s);
}

static bool memory_type(Transfer *t, uint32_t mask, VkMemoryPropertyFlags flags, VkMemoryAllocateInfo *info) {
    for (uint32_t i = 0; i < t->memory.memoryTypeCount; i++) {
        if ((mask & (1u << i)) && (t->memory.memoryTypes[i].propertyFlags & flags) == flags) {
            info->memoryTypeIndex = i;
            return true;
        }
    }
    return false;
}

static bool import_source(Slot *s, int fd) {
    Transfer *t = s->owner;
    struct stat st;
    if (fstat(fd, &st) || st.st_size < (int64_t)s->height * s->stride) return false;
    VkDeviceSize bytes = st.st_size;
    VkExternalMemoryBufferCreateInfo ext = { .sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_BUFFER_CREATE_INFO, .handleTypes = DMA };
    VkBufferCreateInfo bc = { .sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO, .pNext = &ext,
        .size = (s->height - 1) * s->stride + s->width * 4, .usage = SRC };
    VkMemoryRequirements req;
    TRY(vkCreateBuffer(t->dev, &bc, NULL, &s->source));
    vkGetBufferMemoryRequirements(t->dev, s->source, &req);
    s->rows = s->height;
    // The implementation can require more memory than the exposed pixel span.
    // Never invent padding beyond the actual fd. Keep the short suffix in a
    // separate transfer buffer, bounded by vkCmdUpdateBuffer's 64 KiB limit.
    if (req.size > bytes) {
        VkDeviceSize rows = (req.size - bytes + s->stride - 1) / s->stride;
        if (rows >= s->height || rows * s->stride > 65536) return false;
        s->rows -= rows;
        s->tail_bytes = bc.size - s->rows * s->stride;
        bc.size -= rows * s->stride;
        vkDestroyBuffer(t->dev, s->source, NULL);
        s->source = VK_NULL_HANDLE;
        TRY(vkCreateBuffer(t->dev, &bc, NULL, &s->source));
        vkGetBufferMemoryRequirements(t->dev, s->source, &req);
        if (req.size > bytes) return false;
    }
    VkMemoryFdPropertiesKHR props = { .sType = VK_STRUCTURE_TYPE_MEMORY_FD_PROPERTIES_KHR };
    TRY(t->fd_info(t->dev, DMA, fd, &props));
    VkImportMemoryFdInfoKHR import = { .sType = VK_STRUCTURE_TYPE_IMPORT_MEMORY_FD_INFO_KHR, .handleType = DMA };
    VkMemoryAllocateInfo alloc = { .sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .pNext = &import, .allocationSize = bytes };
    if (!memory_type(t, req.memoryTypeBits & props.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT, &alloc)) return false;
    import.fd = fcntl(fd, F_DUPFD_CLOEXEC, 0);
    if (import.fd < 0) return false;
    if (vkAllocateMemory(t->dev, &alloc, NULL, &s->source_mem) != VK_SUCCESS) {
        close(import.fd); // Vulkan takes the duplicate only on success.
        return false;
    }
    TRY(vkBindBufferMemory(t->dev, s->source, s->source_mem, 0));
    if (s->tail_bytes) {
        bc.pNext = NULL;
        bc.size = s->tail_bytes;
        bc.usage = SRC | VK_BUFFER_USAGE_TRANSFER_DST_BIT;
        TRY(vkCreateBuffer(t->dev, &bc, NULL, &s->tail));
        vkGetBufferMemoryRequirements(t->dev, s->tail, &req);
        alloc.pNext = NULL;
        alloc.allocationSize = req.size;
        if (!memory_type(t, req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, &alloc)) return false;
        TRY(vkAllocateMemory(t->dev, &alloc, NULL, &s->tail_mem));
        TRY(vkBindBufferMemory(t->dev, s->tail, s->tail_mem, 0));
    }
    return true;
fail:
    return false;
}

static GLuint import_image(Slot *s, AHardwareBuffer *buffer, VkFormat format) {
    Transfer *t = s->owner;
    VkAndroidHardwareBufferFormatPropertiesANDROID fmt = { .sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_FORMAT_PROPERTIES_ANDROID };
    VkAndroidHardwareBufferPropertiesANDROID properties = { .sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID, .pNext = &fmt };
    TRY(t->ahb_info(t->dev, buffer, &properties));
    if (fmt.format != format || !(fmt.formatFeatures & VK_FORMAT_FEATURE_TRANSFER_DST_BIT)) return 0;
    VkExternalMemoryImageCreateInfo ext = { .sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO, .handleTypes = AHB };
    VkImageCreateInfo ci = { .sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO, .pNext = &ext,
        .imageType = VK_IMAGE_TYPE_2D, .format = format, .extent = { s->width, s->height, 1 },
        .mipLevels = 1, .arrayLayers = 1, .samples = VK_SAMPLE_COUNT_1_BIT, .tiling = VK_IMAGE_TILING_OPTIMAL,
        .usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT };
    TRY(vkCreateImage(t->dev, &ci, NULL, &s->image));
    VkImportAndroidHardwareBufferInfoANDROID import = { .sType = VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID, .buffer = buffer };
    VkMemoryDedicatedAllocateInfo dedicated = { .sType = VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO, .pNext = &import, .image = s->image };
    VkMemoryAllocateInfo alloc = { .sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .pNext = &dedicated, .allocationSize = properties.allocationSize };
    if (!memory_type(t, properties.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, &alloc)) return 0;
    TRY(vkAllocateMemory(t->dev, &alloc, NULL, &s->image_mem));
    TRY(vkBindImageMemory(t->dev, s->image, s->image_mem, 0));
    EGLDisplay display = eglGetCurrentDisplay();
    const EGLAttrib attrs[] = { EGL_IMAGE_PRESERVED, EGL_TRUE, EGL_NONE };
    EGLImage image = eglCreateImage(display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, t->native_buffer(buffer), attrs);
    if (!image) return 0;
    GLint previous;
    GLuint texture = 0;
    glGetIntegerv(GL_TEXTURE_BINDING_2D, &previous);
    glGenTextures(1, &texture);
    if (texture) {
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        t->bind_image(GL_TEXTURE_2D, image);
        glBindTexture(GL_TEXTURE_2D, previous);
    }
    eglDestroyImage(display, image);
    if (glGetError() == GL_NO_ERROR) return texture;
    glDeleteTextures(1, &texture);
fail:
    return 0;
}

Slot *ss_slot_create(Transfer *t, int fd, uint32_t width, uint32_t height, uint32_t stride,
                     bool bgra, GLuint *texture, uint32_t *tail_bytes) {
    Slot *s = calloc(1, sizeof *s);
    if (!s) return NULL;
    *s = (Slot){ .owner = t, .width = width, .height = height, .stride = stride };
    if (!import_source(s, fd)) goto fail;
    VkCommandBufferAllocateInfo ca = { .sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,
        .commandPool = t->pool, .level = VK_COMMAND_BUFFER_LEVEL_PRIMARY, .commandBufferCount = 1 };
    TRY(vkAllocateCommandBuffers(t->dev, &ca, &s->cmd));
    VkFenceCreateInfo fc = { .sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO };
    TRY(vkCreateFence(t->dev, &fc, NULL, &s->fence));
    VkExportSemaphoreCreateInfo export = { .sType = VK_STRUCTURE_TYPE_EXPORT_SEMAPHORE_CREATE_INFO, .handleTypes = SYNC_FD };
    VkSemaphoreCreateInfo sc = { .sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO, .pNext = &export };
    TRY(vkCreateSemaphore(t->dev, &sc, NULL, &s->semaphore));
    // HAL_PIXEL_FORMAT_BGRA_8888 (5) is optional. Confirm its Vulkan format;
    // a device with only RGBA support cannot sample XRGB by swapping channels.
    AHardwareBuffer_Desc desc = { .width = width, .height = height, .layers = 1,
        .format = bgra ? 5 : AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM,
        .usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT };
    AHardwareBuffer *buffer;
    if (AHardwareBuffer_allocate(&desc, &buffer)) goto fail;
    *texture = import_image(s, buffer, bgra ? VK_FORMAT_B8G8R8A8_UNORM : VK_FORMAT_R8G8B8A8_UNORM);
    AHardwareBuffer_release(buffer);
    if (!*texture) goto fail;
    *tail_bytes = s->tail_bytes;
    return s;
fail:
    ss_slot_destroy(s);
    return NULL;
}

bool ss_slot_record(Slot *s, const void *tail) {
    VkCommandBuffer cmd = s->cmd;
    uint32_t family = s->owner->family;
    VkCommandBufferBeginInfo begin = { .sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO,
        .flags = s->tail_bytes ? VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT : 0 };
    TRY(vkBeginCommandBuffer(cmd, &begin));
    VkImageMemoryBarrier image = { .sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER,
        .oldLayout = VK_IMAGE_LAYOUT_UNDEFINED, .newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
        .srcQueueFamilyIndex = VK_QUEUE_FAMILY_FOREIGN_EXT, .dstQueueFamilyIndex = family,
        .dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT, .image = s->image,
        .subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 } };
    VkBufferMemoryBarrier buffer = { .sType = VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER,
        .dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT, .srcQueueFamilyIndex = VK_QUEUE_FAMILY_FOREIGN_EXT,
        .dstQueueFamilyIndex = family, .buffer = s->source, .size = VK_WHOLE_SIZE };
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                         0, 0, NULL, 1, &buffer, 1, &image);
    VkBufferImageCopy copy = { .bufferRowLength = s->stride / 4,
        .imageSubresource = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1 }, .imageExtent = { s->width, s->rows, 1 } };
    vkCmdCopyBufferToImage(cmd, s->source, s->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy);
    if (s->tail_bytes) {
        vkCmdUpdateBuffer(cmd, s->tail, 0, s->tail_bytes, tail);
        VkBufferMemoryBarrier suffix = { .sType = VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER,
            .srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT, .dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT,
            .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED, .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
            .buffer = s->tail, .size = VK_WHOLE_SIZE };
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                             0, 0, NULL, 1, &suffix, 0, NULL);
        copy.imageExtent.height = s->height - s->rows;
        copy.imageOffset.y = s->rows;
        vkCmdCopyBufferToImage(cmd, s->tail, s->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy);
    }
    image.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    image.newLayout = VK_IMAGE_LAYOUT_GENERAL;
    image.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    image.dstAccessMask = 0;
    image.srcQueueFamilyIndex = buffer.srcQueueFamilyIndex = family;
    image.dstQueueFamilyIndex = buffer.dstQueueFamilyIndex = VK_QUEUE_FAMILY_FOREIGN_EXT;
    buffer.srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
    buffer.dstAccessMask = 0;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
                         0, 0, NULL, 1, &buffer, 1, &image);
    return vkEndCommandBuffer(cmd) == VK_SUCCESS;
fail:
    return false;
}

bool ss_slot_submit(Slot *s, int *sync_fd) {
    Transfer *t = s->owner;
    VkSubmitInfo sub = { .sType = VK_STRUCTURE_TYPE_SUBMIT_INFO, .commandBufferCount = 1,
        .pCommandBuffers = &s->cmd, .signalSemaphoreCount = 1, .pSignalSemaphores = &s->semaphore };
    TRY(vkResetFences(t->dev, 1, &s->fence));
    TRY(vkQueueSubmit(t->queue, 1, &sub, s->fence));
    VkSemaphoreGetFdInfoKHR fd = { .sType = VK_STRUCTURE_TYPE_SEMAPHORE_GET_FD_INFO_KHR,
        .handleType = SYNC_FD, .semaphore = s->semaphore };
    // Export transfers the pending signal. On failure the binary semaphore
    // cannot be signalled again; retire this slot once its fence completes.
    if (t->export_fd(t->dev, &fd, sync_fd) != VK_SUCCESS) *sync_fd = -2;
    return true;
fail:
    return false;
}

int ss_slot_status(Slot *s) {
    return vkGetFenceStatus(s->owner->dev, s->fence);
}

void ss_slot_finish(Slot *s) {
    // Only used when destroying the backend, never when closing a window.
    vkWaitForFences(s->owner->dev, 1, &s->fence, VK_TRUE, UINT64_MAX);
}
