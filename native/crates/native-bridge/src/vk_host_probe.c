/*
 * Host-side Vulkan dma-buf import probe (Phase 4.1, one-shot device evidence).
 *
 * Runs inside the app process (untrusted_app) against the ANDROID vendor
 * Vulkan driver - NOT the guest Turnip driver. Answers, in order:
 *   1. Is a Vulkan loader/driver present on the host (PICO OS 6.1.0)?
 *   2. Do device extensions VK_KHR_external_memory_fd /
 *      VK_EXT_external_memory_dma_buf / VK_EXT_image_drm_format_modifier /
 *      VK_KHR_external_semaphore_fd exist?
 *   3. Are RGBA8/BGRA8 importable as DRM_FORMAT_MOD_LINEAR dma-bufs?
 *   4. Modifier import test (only with VK_EXT_image_drm_format_modifier):
 *      allocate a 64x64 dma-buf from /dev/dma_heap/system, import it as a
 *      LINEAR image, clear it on the GPU, mmap the buffer back and hash.
 *   5. Opaque import test (fd import WITHOUT the modifier contract): CPU-write
 *      a known pattern, import as OPTIMAL, copy image->staging buffer and
 *      verify the pattern survives (content direction); then GPU-clear and
 *      verify the linear bytes in the dma-buf (layout direction).
 *   6. (If available) export a binary semaphore as a sync_file fd.
 *
 * Never aborts: every failure is recorded in the result struct. All Vulkan
 * entry points are loaded dynamically (dlopen) so a missing loader cannot
 * break libspatial_native.so loading.
 */
#define VK_USE_PLATFORM_ANDROID_KHR 1
#include <dlfcn.h>
#include <fcntl.h>
#include <poll.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>
#include <vulkan/vulkan.h>

/* linux/dma-heap.h UAPI (NDK has no copy). */
#define DMA_HEAP_IOCTL_ALLOC 0xC0184800ull
struct dma_heap_allocation_data {
    uint64_t len;
    uint32_t fd;
    uint32_t fd_flags;
    uint64_t heap_flags;
};
/* drm_fourcc.h is not shipped by the NDK either; LINEAR is the only
 * modifier this probe tests. */
#define DRM_FORMAT_MOD_LINEAR 0ull

#define PROBE_WIDTH 64
#define PROBE_HEIGHT 64
#define PROBE_BYTES (PROBE_WIDTH * PROBE_HEIGHT * 4)
#define PROBE_ROW (PROBE_WIDTH * 4)
#define MAX_MODS 32

typedef struct {
    int32_t ok;
    char loader_error[256];
    uint32_t instance_api_version;
    uint32_t physical_device_count;
    char device_name[256];
    uint32_t device_api_version;
    uint32_t driver_version;
    uint32_t vendor_id;
    uint32_t device_id;
    char device_type[64];
    int32_t instance_ext_surface;
    int32_t instance_ext_android_surface;
    int32_t dev_ext_external_memory_fd;
    int32_t dev_ext_external_memory_dma_buf;
    int32_t dev_ext_image_drm_format_modifier;
    int32_t dev_ext_external_semaphore_fd;
    int32_t dev_ext_swapchain;
    int32_t fmt_rgba8_linear;
    int32_t fmt_rgba8_optimal;
    int32_t fmt_rgba8_mod_count;
    uint64_t fmt_rgba8_mods[MAX_MODS];
    int32_t fmt_bgra8_linear;
    int32_t fmt_bgra8_optimal;
    int32_t fmt_bgra8_mod_count;
    uint64_t fmt_bgra8_mods[MAX_MODS];
    int32_t import_query_rgba8_linear; /* VkResult */
    int32_t import_query_bgra8_linear; /* VkResult */
    int32_t dma_heap_open_ok;
    int32_t dma_heap_alloc_ok;
    /* modifier-based import test (VK_EXT_image_drm_format_modifier) */
    int32_t import_attempted;
    int32_t import_result; /* VkResult of image/memory/bind sequence */
    char import_error[256];
    uint64_t readback_hash;
    uint64_t expected_hash;
    int32_t readback_ok;
    /* opaque fd import test (no modifier contract) */
    int32_t opaque_attempted;
    int32_t opaque_result; /* VkResult of the failing step */
    char opaque_error[256];
    int32_t opaque_image_readback_ok;
    uint64_t opaque_image_hash;
    uint64_t opaque_image_expected_hash;
    int32_t opaque_gpu_clear_ok;
    uint64_t opaque_gpu_clear_hash;
    uint64_t opaque_gpu_clear_expected_hash;
    int32_t sync_export_result; /* VkResult; VK_SUCCESS==0; 1 = skipped */
    uint32_t probe_ms;
} VkHostProbeResult;

/* ------------------------------------------------------------------ */
/* helpers                                                             */
/* ------------------------------------------------------------------ */

static void set_err(VkHostProbeResult *r, const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(r->import_error, sizeof(r->import_error), fmt, ap);
    va_end(ap);
}

static void set_opaque_err(VkHostProbeResult *r, const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(r->opaque_error, sizeof(r->opaque_error), fmt, ap);
    va_end(ap);
}

static uint64_t now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000u + (uint64_t)ts.tv_nsec / 1000000u;
}

static int has_ext(uint32_t count, const VkExtensionProperties *props, const char *name) {
    for (uint32_t i = 0; i < count; i++) {
        if (strcmp(props[i].extensionName, name) == 0) return 1;
    }
    return 0;
}

static void fnv_update(uint64_t *h, const uint8_t *data, size_t len) {
    for (size_t i = 0; i < len; i++) {
        *h ^= data[i];
        *h *= 0x100000001b3ull;
    }
}

/* FNV-1a-64 over PROBE_WIDTH*4 bytes per row for PROBE_HEIGHT rows of a
 * tightly packed RGBA8 buffer. */
static uint64_t hash_tight_rows(const uint8_t *base, uint32_t row_pitch) {
    uint64_t h = 0xcbf29ce484222325ull;
    for (uint32_t y = 0; y < PROBE_HEIGHT; y++)
        fnv_update(&h, base + (size_t)y * row_pitch, PROBE_ROW);
    return h;
}

/* FNV-1a-64 of the expected pattern for 64x64 RGBA8 rows. */
static uint64_t pattern_hash(uint8_t r, uint8_t g, uint8_t b, uint8_t a) {
    uint8_t row[PROBE_ROW];
    for (uint32_t x = 0; x < PROBE_WIDTH; x++) {
        row[x * 4 + 0] = r;
        row[x * 4 + 1] = g;
        row[x * 4 + 2] = b;
        row[x * 4 + 3] = a;
    }
    uint64_t h = 0xcbf29ce484222325ull;
    for (uint32_t y = 0; y < PROBE_HEIGHT; y++) fnv_update(&h, row, sizeof(row));
    return h;
}

/* ------------------------------------------------------------------ */
/* probe                                                               */
/* ------------------------------------------------------------------ */

int vk_host_probe_run(VkHostProbeResult *r) {
    uint64_t t0 = now_ms();
    memset(r, 0, sizeof(*r));
    r->sync_export_result = 1; /* skipped until attempted */

    void *lib = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib) {
        snprintf(r->loader_error, sizeof(r->loader_error), "%s",
                 dlerror() ? dlerror() : "dlopen failed");
        r->probe_ms = (uint32_t)(now_ms() - t0);
        return 0;
    }
    PFN_vkGetInstanceProcAddr vkGIPA =
        (PFN_vkGetInstanceProcAddr)dlsym(lib, "vkGetInstanceProcAddr");
    if (!vkGIPA) {
        snprintf(r->loader_error, sizeof(r->loader_error),
                 "vkGetInstanceProcAddr missing");
        r->probe_ms = (uint32_t)(now_ms() - t0);
        return 0;
    }

    /* pre-instance entry points only (loaders may reject NULL-instance
     * lookups for physical-device functions) */
#define LOAD_GLOBAL(fn)                                                        \
    PFN_##fn p_##fn = (PFN_##fn)vkGIPA(VK_NULL_HANDLE, #fn);                  \
    if (!p_##fn) {                                                            \
        set_err(r, "missing entry point " #fn);                               \
        r->probe_ms = (uint32_t)(now_ms() - t0);                              \
        return 0;                                                             \
    }
    LOAD_GLOBAL(vkEnumerateInstanceExtensionProperties)
    LOAD_GLOBAL(vkCreateInstance)
#undef LOAD_GLOBAL

    PFN_vkEnumerateInstanceVersion p_vkEnumerateInstanceVersion =
        (PFN_vkEnumerateInstanceVersion)vkGIPA(VK_NULL_HANDLE, "vkEnumerateInstanceVersion");
    if (p_vkEnumerateInstanceVersion) {
        uint32_t ver = 0;
        if (p_vkEnumerateInstanceVersion(&ver) == VK_SUCCESS) {
            r->instance_api_version = ver;
        }
    }

    /* instance extensions */
    uint32_t iext_count = 0;
    p_vkEnumerateInstanceExtensionProperties(NULL, &iext_count, NULL);
    VkExtensionProperties *iexts = (VkExtensionProperties *)calloc(iext_count, sizeof(*iexts));
    p_vkEnumerateInstanceExtensionProperties(NULL, &iext_count, iexts);
    int has_ksurface = has_ext(iext_count, iexts, VK_KHR_SURFACE_EXTENSION_NAME);
    int has_kandroid = has_ext(iext_count, iexts, VK_KHR_ANDROID_SURFACE_EXTENSION_NAME);
    int has_kprops2 = has_ext(iext_count, iexts, VK_KHR_GET_PHYSICAL_DEVICE_PROPERTIES_2_EXTENSION_NAME);
    int has_kextmem = has_ext(iext_count, iexts, VK_KHR_EXTERNAL_MEMORY_CAPABILITIES_EXTENSION_NAME);
    r->instance_ext_surface = has_ksurface;
    r->instance_ext_android_surface = has_kandroid;

    const char *want_i[4];
    uint32_t want_n = 0;
    if (has_ksurface) want_i[want_n++] = VK_KHR_SURFACE_EXTENSION_NAME;
    if (has_kandroid) want_i[want_n++] = VK_KHR_ANDROID_SURFACE_EXTENSION_NAME;
    if (has_kprops2) want_i[want_n++] = VK_KHR_GET_PHYSICAL_DEVICE_PROPERTIES_2_EXTENSION_NAME;
    if (has_kextmem) want_i[want_n++] = VK_KHR_EXTERNAL_MEMORY_CAPABILITIES_EXTENSION_NAME;

    VkApplicationInfo app = {0};
    app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    app.pApplicationName = "spatial-host-vk-probe";
    app.applicationVersion = VK_MAKE_VERSION(0, 1, 0);
    app.apiVersion = r->instance_api_version ? r->instance_api_version : VK_API_VERSION_1_0;

    VkInstanceCreateInfo ici = {0};
    ici.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    ici.pApplicationInfo = &app;
    ici.enabledExtensionCount = want_n;
    ici.ppEnabledExtensionNames = want_i;

    VkInstance inst = VK_NULL_HANDLE;
    if (p_vkCreateInstance(&ici, NULL, &inst) != VK_SUCCESS) {
        set_err(r, "vkCreateInstance failed");
        r->probe_ms = (uint32_t)(now_ms() - t0);
        return 0;
    }

    /* everything else via the instance trampoline */
#define LOAD2(fn)                                                              \
    PFN_##fn p_##fn = (PFN_##fn)vkGIPA(inst, #fn);                             \
    if (!p_##fn) {                                                             \
        set_err(r, "missing device entry point " #fn);                         \
        p_vkDestroyInstance(inst, NULL);                                       \
        r->probe_ms = (uint32_t)(now_ms() - t0);                               \
        return 0;                                                              \
    }
    LOAD2(vkDestroyInstance)
    LOAD2(vkDestroyDevice)
    LOAD2(vkEnumeratePhysicalDevices)
    LOAD2(vkGetPhysicalDeviceProperties)
    LOAD2(vkEnumerateDeviceExtensionProperties)
    LOAD2(vkGetPhysicalDeviceQueueFamilyProperties)
    LOAD2(vkCreateDevice)
    LOAD2(vkGetPhysicalDeviceFormatProperties2)
    LOAD2(vkGetPhysicalDeviceImageFormatProperties2)
    LOAD2(vkCreateImage)
    LOAD2(vkGetImageMemoryRequirements2)
    LOAD2(vkAllocateMemory)
    LOAD2(vkFreeMemory)
    LOAD2(vkBindImageMemory)
    LOAD2(vkGetImageSubresourceLayout)
    LOAD2(vkCreateCommandPool)
    LOAD2(vkDestroyCommandPool)
    LOAD2(vkAllocateCommandBuffers)
    LOAD2(vkFreeCommandBuffers)
    LOAD2(vkBeginCommandBuffer)
    LOAD2(vkEndCommandBuffer)
    LOAD2(vkCmdClearColorImage)
    LOAD2(vkCmdCopyImageToBuffer)
    LOAD2(vkCmdPipelineBarrier)
    LOAD2(vkQueueSubmit)
    LOAD2(vkQueueWaitIdle)
    LOAD2(vkDestroyImage)
    LOAD2(vkCreateSemaphore)
    LOAD2(vkDestroySemaphore)
    LOAD2(vkCreateBuffer)
    LOAD2(vkDestroyBuffer)
    LOAD2(vkGetBufferMemoryRequirements)
    LOAD2(vkBindBufferMemory)
    LOAD2(vkMapMemory)
    LOAD2(vkUnmapMemory)
#undef LOAD2

    uint32_t pd_count = 0;
    p_vkEnumeratePhysicalDevices(inst, &pd_count, NULL);
    r->physical_device_count = pd_count;
    if (pd_count == 0) {
        p_vkDestroyInstance(inst, NULL);
        r->ok = 1; /* loader works, no driver: decisive negative */
        r->probe_ms = (uint32_t)(now_ms() - t0);
        return 0;
    }
    VkPhysicalDevice *pds = (VkPhysicalDevice *)calloc(pd_count, sizeof(*pds));
    p_vkEnumeratePhysicalDevices(inst, &pd_count, pds);
    VkPhysicalDevice pd = pds[0];

    VkPhysicalDeviceProperties props;
    p_vkGetPhysicalDeviceProperties(pd, &props);
    snprintf(r->device_name, sizeof(r->device_name), "%s", props.deviceName);
    r->device_api_version = props.apiVersion;
    r->driver_version = props.driverVersion;
    r->vendor_id = props.vendorID;
    r->device_id = props.deviceID;
    switch (props.deviceType) {
    case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU: snprintf(r->device_type, sizeof(r->device_type), "integrated"); break;
    case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU: snprintf(r->device_type, sizeof(r->device_type), "discrete"); break;
    case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU: snprintf(r->device_type, sizeof(r->device_type), "virtual"); break;
    case VK_PHYSICAL_DEVICE_TYPE_CPU: snprintf(r->device_type, sizeof(r->device_type), "cpu"); break;
    default: snprintf(r->device_type, sizeof(r->device_type), "other"); break;
    }

    /* device extensions */
    uint32_t dext_count = 0;
    p_vkEnumerateDeviceExtensionProperties(pd, NULL, &dext_count, NULL);
    VkExtensionProperties *dexts = (VkExtensionProperties *)calloc(dext_count, sizeof(*dexts));
    p_vkEnumerateDeviceExtensionProperties(pd, NULL, &dext_count, dexts);
    r->dev_ext_external_memory_fd = has_ext(dext_count, dexts, VK_KHR_EXTERNAL_MEMORY_FD_EXTENSION_NAME);
    r->dev_ext_external_memory_dma_buf = has_ext(dext_count, dexts, VK_EXT_EXTERNAL_MEMORY_DMA_BUF_EXTENSION_NAME);
    r->dev_ext_image_drm_format_modifier = has_ext(dext_count, dexts, VK_EXT_IMAGE_DRM_FORMAT_MODIFIER_EXTENSION_NAME);
    r->dev_ext_external_semaphore_fd = has_ext(dext_count, dexts, VK_KHR_EXTERNAL_SEMAPHORE_FD_EXTENSION_NAME);
    r->dev_ext_swapchain = has_ext(dext_count, dexts, VK_KHR_SWAPCHAIN_EXTENSION_NAME);

    /* format + modifier properties (RGBA8 / BGRA8) */
    if (r->dev_ext_image_drm_format_modifier) {
        VkDrmFormatModifierPropertiesEXT mods_rgba8[MAX_MODS];
        VkDrmFormatModifierPropertiesEXT mods_bgra8[MAX_MODS];
        /* returned-only struct: no sType member */
        memset(mods_rgba8, 0, sizeof(mods_rgba8));
        memset(mods_bgra8, 0, sizeof(mods_bgra8));
        VkDrmFormatModifierPropertiesListEXT list_rgba8 = {0};
        list_rgba8.sType = VK_STRUCTURE_TYPE_DRM_FORMAT_MODIFIER_PROPERTIES_LIST_EXT;
        list_rgba8.pDrmFormatModifierProperties = mods_rgba8;
        list_rgba8.drmFormatModifierCount = MAX_MODS;
        VkDrmFormatModifierPropertiesListEXT list_bgra8 = list_rgba8;
        list_bgra8.pDrmFormatModifierProperties = mods_bgra8;

        VkFormatProperties2 fp2 = {0};
        fp2.sType = VK_STRUCTURE_TYPE_FORMAT_PROPERTIES_2;
        fp2.pNext = &list_rgba8;
        p_vkGetPhysicalDeviceFormatProperties2(pd, VK_FORMAT_R8G8B8A8_UNORM, &fp2);
        r->fmt_rgba8_linear = (fp2.formatProperties.linearTilingFeatures &
                               (VK_FORMAT_FEATURE_TRANSFER_DST_BIT | VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT)) ==
                              (VK_FORMAT_FEATURE_TRANSFER_DST_BIT | VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT);
        r->fmt_rgba8_optimal = (fp2.formatProperties.optimalTilingFeatures &
                                (VK_FORMAT_FEATURE_TRANSFER_DST_BIT | VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT)) ==
                               (VK_FORMAT_FEATURE_TRANSFER_DST_BIT | VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT);
        r->fmt_rgba8_mod_count = (int32_t)(list_rgba8.drmFormatModifierCount > MAX_MODS
                                               ? MAX_MODS
                                               : list_rgba8.drmFormatModifierCount);
        for (int i = 0; i < r->fmt_rgba8_mod_count; i++)
            r->fmt_rgba8_mods[i] = mods_rgba8[i].drmFormatModifier;

        fp2.pNext = &list_bgra8;
        p_vkGetPhysicalDeviceFormatProperties2(pd, VK_FORMAT_B8G8R8A8_UNORM, &fp2);
        r->fmt_bgra8_linear = (fp2.formatProperties.linearTilingFeatures &
                               (VK_FORMAT_FEATURE_TRANSFER_DST_BIT | VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT)) ==
                              (VK_FORMAT_FEATURE_TRANSFER_DST_BIT | VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT);
        r->fmt_bgra8_optimal = (fp2.formatProperties.optimalTilingFeatures &
                                (VK_FORMAT_FEATURE_TRANSFER_DST_BIT | VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT)) ==
                               (VK_FORMAT_FEATURE_TRANSFER_DST_BIT | VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT);
        r->fmt_bgra8_mod_count = (int32_t)(list_bgra8.drmFormatModifierCount > MAX_MODS
                                               ? MAX_MODS
                                               : list_bgra8.drmFormatModifierCount);
        for (int i = 0; i < r->fmt_bgra8_mod_count; i++)
            r->fmt_bgra8_mods[i] = mods_bgra8[i].drmFormatModifier;
    }

    /* import queries: DMA_BUF + LINEAR modifier */
    if (r->dev_ext_image_drm_format_modifier && r->dev_ext_external_memory_dma_buf) {
        VkPhysicalDeviceExternalImageFormatInfo ext = {0};
        ext.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_IMAGE_FORMAT_INFO;
        ext.handleType = VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT;
        VkPhysicalDeviceImageDrmFormatModifierInfoEXT modinfo = {0};
        modinfo.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_DRM_FORMAT_MODIFIER_INFO_EXT;
        modinfo.pNext = &ext;
        modinfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        modinfo.drmFormatModifier = DRM_FORMAT_MOD_LINEAR;

        VkPhysicalDeviceImageFormatInfo2 fmtinfo = {0};
        fmtinfo.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_FORMAT_INFO_2;
        fmtinfo.pNext = &modinfo;
        fmtinfo.format = VK_FORMAT_R8G8B8A8_UNORM;
        fmtinfo.type = VK_IMAGE_TYPE_2D;
        fmtinfo.tiling = VK_IMAGE_TILING_DRM_FORMAT_MODIFIER_EXT;
        fmtinfo.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
        VkImageFormatProperties2 ip2 = {0};
        ip2.sType = VK_STRUCTURE_TYPE_IMAGE_FORMAT_PROPERTIES_2;
        r->import_query_rgba8_linear = p_vkGetPhysicalDeviceImageFormatProperties2(pd, &fmtinfo, &ip2);

        fmtinfo.format = VK_FORMAT_B8G8R8A8_UNORM;
        r->import_query_bgra8_linear = p_vkGetPhysicalDeviceImageFormatProperties2(pd, &fmtinfo, &ip2);
    } else {
        r->import_query_rgba8_linear = VK_ERROR_EXTENSION_NOT_PRESENT;
        r->import_query_bgra8_linear = VK_ERROR_EXTENSION_NOT_PRESENT;
    }

    /* real import tests: need fd + dma-buf import */
    const char *want_d[4];
    uint32_t want_dn = 0;
    if (r->dev_ext_external_memory_fd) want_d[want_dn++] = VK_KHR_EXTERNAL_MEMORY_FD_EXTENSION_NAME;
    if (r->dev_ext_external_memory_dma_buf) want_d[want_dn++] = VK_EXT_EXTERNAL_MEMORY_DMA_BUF_EXTENSION_NAME;
    if (r->dev_ext_image_drm_format_modifier) want_d[want_dn++] = VK_EXT_IMAGE_DRM_FORMAT_MODIFIER_EXTENSION_NAME;
    if (r->dev_ext_external_semaphore_fd) want_d[want_dn++] = VK_KHR_EXTERNAL_SEMAPHORE_FD_EXTENSION_NAME;

    int has_modifier_import = r->dev_ext_external_memory_fd && r->dev_ext_external_memory_dma_buf &&
                              r->dev_ext_image_drm_format_modifier &&
                              r->import_query_rgba8_linear == VK_SUCCESS;
    int can_import = r->dev_ext_external_memory_fd && r->dev_ext_external_memory_dma_buf;

    if (can_import) {
        /* host-side dma-buf from the standard system heap (B4 fact) */
        int heap_fd = open("/dev/dma_heap/system", O_RDONLY);
        r->dma_heap_open_ok = heap_fd >= 0;
        int buf_fd = -1;
        if (heap_fd >= 0) {
            struct dma_heap_allocation_data alloc = {0};
            alloc.len = PROBE_BYTES;
            alloc.fd_flags = O_RDWR;
            if (ioctl(heap_fd, DMA_HEAP_IOCTL_ALLOC, &alloc) == 0) {
                buf_fd = (int)alloc.fd;
                r->dma_heap_alloc_ok = 1;
            }
        }

        if (buf_fd >= 0) {
            /* queue family: first graphics-capable */
            uint32_t qf_count = 0;
            p_vkGetPhysicalDeviceQueueFamilyProperties(pd, &qf_count, NULL);
            VkQueueFamilyProperties *qfs =
                (VkQueueFamilyProperties *)calloc(qf_count, sizeof(*qfs));
            p_vkGetPhysicalDeviceQueueFamilyProperties(pd, &qf_count, qfs);
            int32_t family = -1;
            for (uint32_t i = 0; i < qf_count; i++) {
                if (qfs[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) { family = (int32_t)i; break; }
            }
            free(qfs);

            VkDevice dev = VK_NULL_HANDLE;
            if (family >= 0) {
                float prio = 1.0f;
                VkDeviceQueueCreateInfo qci = {0};
                qci.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
                qci.queueFamilyIndex = (uint32_t)family;
                qci.queueCount = 1;
                qci.pQueuePriorities = &prio;
                VkDeviceCreateInfo dci = {0};
                dci.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
                dci.queueCreateInfoCount = 1;
                dci.pQueueCreateInfos = &qci;
                dci.enabledExtensionCount = want_dn;
                dci.ppEnabledExtensionNames = want_d;
                if (p_vkCreateDevice(pd, &dci, NULL, &dev) != VK_SUCCESS) {
                    set_err(r, "vkCreateDevice failed");
                    r->import_attempted = 1;
                }
            }

            if (dev != VK_NULL_HANDLE) {
                PFN_vkGetSemaphoreFdKHR p_vkGetSemaphoreFdKHR =
                    (PFN_vkGetSemaphoreFdKHR)vkGIPA(inst, "vkGetSemaphoreFdKHR");
                PFN_vkGetDeviceQueue p_vkGetDeviceQueue =
                    (PFN_vkGetDeviceQueue)vkGIPA(inst, "vkGetDeviceQueue");
                VkQueue queue = VK_NULL_HANDLE;
                if (p_vkGetDeviceQueue)
                    p_vkGetDeviceQueue(dev, (uint32_t)family, 0, &queue);

                if (has_modifier_import) {
                    r->import_attempted = 1;
                    VkSubresourceLayout plane_layout = {0};
                    VkImageDrmFormatModifierExplicitCreateInfoEXT dmcreate = {0};
                    dmcreate.sType = VK_STRUCTURE_TYPE_IMAGE_DRM_FORMAT_MODIFIER_EXPLICIT_CREATE_INFO_EXT;
                    dmcreate.drmFormatModifier = DRM_FORMAT_MOD_LINEAR;
                    dmcreate.drmFormatModifierPlaneCount = 1;
                    dmcreate.pPlaneLayouts = &plane_layout;

                    VkImageCreateInfo imgci = {0};
                    imgci.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
                    imgci.pNext = &dmcreate;
                    imgci.imageType = VK_IMAGE_TYPE_2D;
                    imgci.format = VK_FORMAT_R8G8B8A8_UNORM;
                    imgci.extent = (VkExtent3D){PROBE_WIDTH, PROBE_HEIGHT, 1};
                    imgci.mipLevels = 1;
                    imgci.arrayLayers = 1;
                    imgci.samples = VK_SAMPLE_COUNT_1_BIT;
                    imgci.tiling = VK_IMAGE_TILING_DRM_FORMAT_MODIFIER_EXT;
                    imgci.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
                    imgci.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;

                    VkImage img = VK_NULL_HANDLE;
                    r->import_result = p_vkCreateImage(dev, &imgci, NULL, &img);
                    if (img != VK_NULL_HANDLE) {
                        VkImageMemoryRequirementsInfo2 imr2 = {0};
                        imr2.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_REQUIREMENTS_INFO_2;
                        imr2.image = img;
                        VkMemoryRequirements2 mr2 = {0};
                        mr2.sType = VK_STRUCTURE_TYPE_MEMORY_REQUIREMENTS_2;
                        p_vkGetImageMemoryRequirements2(dev, &imr2, &mr2);

                        int import_fd = dup(buf_fd);
                        VkImportMemoryFdInfoKHR imp = {0};
                        imp.sType = VK_STRUCTURE_TYPE_IMPORT_MEMORY_FD_INFO_KHR;
                        imp.handleType = VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT;
                        imp.fd = import_fd;
                        VkMemoryAllocateInfo mai = {0};
                        mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
                        mai.pNext = &imp;
                        mai.allocationSize = mr2.memoryRequirements.size;
                        for (uint32_t i = 0; i < 32; i++) {
                            if (mr2.memoryRequirements.memoryTypeBits & (1u << i)) {
                                mai.memoryTypeIndex = i;
                                break;
                            }
                        }
                        VkDeviceMemory mem = VK_NULL_HANDLE;
                        r->import_result = p_vkAllocateMemory(dev, &mai, NULL, &mem);
                        if (mem != VK_NULL_HANDLE) {
                            r->import_result = p_vkBindImageMemory(dev, img, mem, 0);
                            if (r->import_result == VK_SUCCESS) {
                                VkCommandPoolCreateInfo pci = {0};
                                pci.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
                                pci.queueFamilyIndex = (uint32_t)family;
                                VkCommandPool pool = VK_NULL_HANDLE;
                                r->import_result = p_vkCreateCommandPool(dev, &pci, NULL, &pool);
                                if (pool != VK_NULL_HANDLE) {
                                    VkCommandBufferAllocateInfo cai = {0};
                                    cai.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
                                    cai.commandPool = pool;
                                    cai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
                                    cai.commandBufferCount = 1;
                                    VkCommandBuffer cb = VK_NULL_HANDLE;
                                    r->import_result = p_vkAllocateCommandBuffers(dev, &cai, &cb);
                                    if (cb != VK_NULL_HANDLE) {
                                        VkCommandBufferBeginInfo bi = {0};
                                        bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
                                        r->import_result = p_vkBeginCommandBuffer(cb, &bi);
                                        if (r->import_result == VK_SUCCESS) {
                                            VkImageMemoryBarrier bar0 = {0};
                                            bar0.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
                                            bar0.srcAccessMask = 0;
                                            bar0.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
                                            bar0.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
                                            bar0.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
                                            bar0.image = img;
                                            bar0.subresourceRange = (VkImageSubresourceRange){
                                                VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
                                            p_vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                                                                   VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0,
                                                                   NULL, 0, NULL, 1, &bar0);
                                            VkClearColorValue cc = {{0.25f, 0.5f, 0.75f, 1.0f}};
                                            p_vkCmdClearColorImage(cb, img, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                                                                   &cc, 1,
                                                                   &(VkImageSubresourceRange){
                                                                       VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1});
                                            r->import_result = p_vkEndCommandBuffer(cb);

                                            VkSubmitInfo si = {0};
                                            si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
                                            si.commandBufferCount = 1;
                                            si.pCommandBuffers = &cb;
                                            r->import_result = p_vkQueueSubmit(queue, 1, &si, VK_NULL_HANDLE);
                                            p_vkQueueWaitIdle(queue);

                                            VkImageSubresource sub = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0};
                                            VkSubresourceLayout layout = {0};
                                            p_vkGetImageSubresourceLayout(dev, img, &sub, &layout);
                                            uint8_t *map = mmap(NULL, PROBE_BYTES, PROT_READ,
                                                                MAP_SHARED, buf_fd, 0);
                                            if (map != MAP_FAILED) {
                                                uint32_t row_pitch =
                                                    layout.rowPitch ? layout.rowPitch : PROBE_ROW;
                                                if (row_pitch < PROBE_ROW) row_pitch = PROBE_ROW;
                                                r->readback_hash = hash_tight_rows(map, row_pitch);
                                                /* clear color 0.25/0.5/0.75 -> R=64,G=128,B=192 */
                                                r->expected_hash = pattern_hash(64, 128, 192, 255);
                                                r->readback_ok =
                                                    (r->readback_hash == r->expected_hash);
                                                munmap(map, PROBE_BYTES);
                                            } else {
                                                set_err(r, "mmap of imported dma-buf failed");
                                            }
                                        }
                                        p_vkFreeCommandBuffers(dev, pool, 1, &cb);
                                    }
                                    p_vkDestroyCommandPool(dev, pool, NULL);
                                }
                            } else {
                                set_err(r, "vkBindImageMemory failed");
                            }
                            p_vkFreeMemory(dev, mem, NULL);
                        } else {
                            set_err(r, "vkAllocateMemory(import) failed");
                        }
                        p_vkDestroyImage(dev, img, NULL);
                    } else {
                        set_err(r, "vkCreateImage(drm modifier) failed");
                    }
                } else {
                    /* opaque fd import: OPTIMAL tiling, no modifier contract.
                     * Direction 1: CPU-written pattern -> image -> staging
                     * buffer (does the GPU see the guest's linear bytes?).
                     * Direction 2: GPU clear -> dma-buf mmap (do writes land
                     * as linear bytes, i.e. no hidden re-tiling?). */
                    r->opaque_attempted = 1;

                    uint8_t *wmap = mmap(NULL, PROBE_BYTES, PROT_READ | PROT_WRITE,
                                         MAP_SHARED, buf_fd, 0);
                    if (wmap == MAP_FAILED) {
                        set_opaque_err(r, "mmap of dma-buf failed");
                    } else {
                        for (uint32_t y = 0; y < PROBE_HEIGHT; y++) {
                            uint8_t *row = wmap + (size_t)y * PROBE_ROW;
                            for (uint32_t x = 0; x < PROBE_WIDTH; x++) {
                                row[x * 4 + 0] = 64;
                                row[x * 4 + 1] = 128;
                                row[x * 4 + 2] = 192;
                                row[x * 4 + 3] = 255;
                            }
                        }
                        munmap(wmap, PROBE_BYTES);

                        VkExternalMemoryImageCreateInfo emici = {0};
                        emici.sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO;
                        emici.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT;

                        VkImageCreateInfo imgci = {0};
                        imgci.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
                        imgci.pNext = &emici;
                        imgci.imageType = VK_IMAGE_TYPE_2D;
                        imgci.format = VK_FORMAT_R8G8B8A8_UNORM;
                        imgci.extent = (VkExtent3D){PROBE_WIDTH, PROBE_HEIGHT, 1};
                        imgci.mipLevels = 1;
                        imgci.arrayLayers = 1;
                        imgci.samples = VK_SAMPLE_COUNT_1_BIT;
                        imgci.tiling = VK_IMAGE_TILING_OPTIMAL;
                        imgci.usage = VK_IMAGE_USAGE_TRANSFER_SRC_BIT |
                                      VK_IMAGE_USAGE_TRANSFER_DST_BIT |
                                      VK_IMAGE_USAGE_SAMPLED_BIT;
                        imgci.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;

                        VkImage img = VK_NULL_HANDLE;
                        r->opaque_result = p_vkCreateImage(dev, &imgci, NULL, &img);
                        if (img != VK_NULL_HANDLE) {
                            VkImageMemoryRequirementsInfo2 imr2 = {0};
                            imr2.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_REQUIREMENTS_INFO_2;
                            imr2.image = img;
                            VkMemoryRequirements2 mr2 = {0};
                            mr2.sType = VK_STRUCTURE_TYPE_MEMORY_REQUIREMENTS_2;
                            p_vkGetImageMemoryRequirements2(dev, &imr2, &mr2);

                            int import_fd = dup(buf_fd);
                            VkImportMemoryFdInfoKHR imp = {0};
                            imp.sType = VK_STRUCTURE_TYPE_IMPORT_MEMORY_FD_INFO_KHR;
                            imp.handleType = VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT;
                            imp.fd = import_fd;
                            VkMemoryAllocateInfo mai = {0};
                            mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
                            mai.pNext = &imp;
                            mai.allocationSize = mr2.memoryRequirements.size;
                            for (uint32_t i = 0; i < 32; i++) {
                                if (mr2.memoryRequirements.memoryTypeBits & (1u << i)) {
                                    mai.memoryTypeIndex = i;
                                    break;
                                }
                            }
                            VkDeviceMemory mem = VK_NULL_HANDLE;
                            r->opaque_result = p_vkAllocateMemory(dev, &mai, NULL, &mem);
                            if (mem != VK_NULL_HANDLE) {
                                r->opaque_result = p_vkBindImageMemory(dev, img, mem, 0);
                                if (r->opaque_result == VK_SUCCESS) {
                                    /* staging buffer (host-visible) */
                                    VkBufferCreateInfo bci = {0};
                                    bci.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
                                    bci.size = PROBE_BYTES;
                                    bci.usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT;
                                    VkBuffer staging = VK_NULL_HANDLE;
                                    r->opaque_result = p_vkCreateBuffer(dev, &bci, NULL, &staging);
                                    if (staging != VK_NULL_HANDLE) {
                                        VkMemoryRequirements breq = {0};
                                        p_vkGetBufferMemoryRequirements(dev, staging, &breq);
                                        VkMemoryAllocateInfo bmai = {0};
                                        bmai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
                                        bmai.allocationSize = breq.size;
                                        int found_host = 0;
                                        VkPhysicalDeviceMemoryProperties mp = {0};
                                        PFN_vkGetPhysicalDeviceMemoryProperties p_vkGetPhysicalDeviceMemoryProperties =
                                            (PFN_vkGetPhysicalDeviceMemoryProperties)vkGIPA(inst,
                                                "vkGetPhysicalDeviceMemoryProperties");
                                        if (p_vkGetPhysicalDeviceMemoryProperties)
                                            p_vkGetPhysicalDeviceMemoryProperties(pd, &mp);
                                        for (uint32_t i = 0; i < mp.memoryTypeCount; i++) {
                                            if ((breq.memoryTypeBits & (1u << i)) &&
                                                (mp.memoryTypes[i].propertyFlags &
                                                 (VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT |
                                                  VK_MEMORY_PROPERTY_HOST_COHERENT_BIT))) {
                                                bmai.memoryTypeIndex = i;
                                                found_host = 1;
                                                break;
                                            }
                                        }
                                        if (!found_host) {
                                            for (uint32_t i = 0; i < 32; i++) {
                                                if (breq.memoryTypeBits & (1u << i)) {
                                                    bmai.memoryTypeIndex = i;
                                                    break;
                                                }
                                            }
                                        }
                                        VkDeviceMemory bmem = VK_NULL_HANDLE;
                                        r->opaque_result = p_vkAllocateMemory(dev, &bmai, NULL, &bmem);
                                        if (bmem != VK_NULL_HANDLE) {
                                            r->opaque_result = p_vkBindBufferMemory(dev, staging, bmem, 0);
                                            if (r->opaque_result == VK_SUCCESS) {
                                                VkCommandPoolCreateInfo pci = {0};
                                                pci.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
                                                pci.queueFamilyIndex = (uint32_t)family;
                                                VkCommandPool pool = VK_NULL_HANDLE;
                                                r->opaque_result = p_vkCreateCommandPool(dev, &pci, NULL, &pool);
                                                if (pool != VK_NULL_HANDLE) {
                                                    VkCommandBufferAllocateInfo cai = {0};
                                                    cai.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
                                                    cai.commandPool = pool;
                                                    cai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
                                                    cai.commandBufferCount = 1;
                                                    VkCommandBuffer cb = VK_NULL_HANDLE;
                                                    r->opaque_result = p_vkAllocateCommandBuffers(dev, &cai, &cb);
                                                    if (cb != VK_NULL_HANDLE) {
                                                        VkCommandBufferBeginInfo bi = {0};
                                                        bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
                                                        r->opaque_result = p_vkBeginCommandBuffer(cb, &bi);
                                                        if (r->opaque_result == VK_SUCCESS) {
                                                            /* direction 1: image -> staging */
                                                            VkImageMemoryBarrier bar1 = {0};
                                                            bar1.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
                                                            bar1.srcAccessMask = VK_ACCESS_HOST_WRITE_BIT;
                                                            bar1.dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
                                                            bar1.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
                                                            bar1.newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
                                                            bar1.image = img;
                                                            bar1.subresourceRange = (VkImageSubresourceRange){
                                                                VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
                                                            p_vkCmdPipelineBarrier(cb,
                                                                                   VK_PIPELINE_STAGE_HOST_BIT,
                                                                                   VK_PIPELINE_STAGE_TRANSFER_BIT,
                                                                                   0, 0, NULL, 0, NULL, 1, &bar1);
                                                            VkBufferImageCopy region = {0};
                                                            region.imageSubresource =
                                                                (VkImageSubresourceLayers){
                                                                    VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                                                            region.imageExtent =
                                                                (VkExtent3D){PROBE_WIDTH, PROBE_HEIGHT, 1};
                                                            p_vkCmdCopyImageToBuffer(cb, img,
                                                                                     VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                                                                                     staging, 1, &region);
                                                            /* direction 2: GPU clear with a
                                                             * different color */
                                                            VkImageMemoryBarrier bar2 = bar1;
                                                            bar2.srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
                                                            bar2.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
                                                            bar2.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
                                                            bar2.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
                                                            p_vkCmdPipelineBarrier(cb,
                                                                                   VK_PIPELINE_STAGE_TRANSFER_BIT,
                                                                                   VK_PIPELINE_STAGE_TRANSFER_BIT,
                                                                                   0, 0, NULL, 0, NULL, 1, &bar2);
                                                            VkClearColorValue cc2 = {{0.784f, 0.392f, 0.196f, 1.0f}};
                                                            p_vkCmdClearColorImage(cb, img,
                                                                                   VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                                                                                   &cc2, 1,
                                                                                   &(VkImageSubresourceRange){
                                                                                       VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1});
                                                            r->opaque_result = p_vkEndCommandBuffer(cb);

                                                            VkSubmitInfo si = {0};
                                                            si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
                                                            si.commandBufferCount = 1;
                                                            si.pCommandBuffers = &cb;
                                                            r->opaque_result = p_vkQueueSubmit(queue, 1, &si, VK_NULL_HANDLE);
                                                            p_vkQueueWaitIdle(queue);

                                                            /* read staging (direction 1) */
                                                            uint8_t *smap = NULL;
                                                            if (p_vkMapMemory(dev, bmem, 0, PROBE_BYTES, 0,
                                                                              (void **)&smap) == VK_SUCCESS &&
                                                                smap) {
                                                                r->opaque_image_hash =
                                                                    hash_tight_rows(smap, PROBE_ROW);
                                                                r->opaque_image_expected_hash =
                                                                    pattern_hash(64, 128, 192, 255);
                                                                r->opaque_image_readback_ok =
                                                                    (r->opaque_image_hash ==
                                                                     r->opaque_image_expected_hash);
                                                                p_vkUnmapMemory(dev, bmem);
                                                            } else {
                                                                set_opaque_err(r, "staging map failed");
                                                            }
                                                            /* read dma-buf (direction 2) */
                                                            uint8_t *rmap = mmap(NULL, PROBE_BYTES, PROT_READ,
                                                                                 MAP_SHARED, buf_fd, 0);
                                                            if (rmap != MAP_FAILED) {
                                                                r->opaque_gpu_clear_hash =
                                                                    hash_tight_rows(rmap, PROBE_ROW);
                                                                /* 0.784/0.392/0.196 -> 200,100,50 */
                                                                r->opaque_gpu_clear_expected_hash =
                                                                    pattern_hash(200, 100, 50, 255);
                                                                r->opaque_gpu_clear_ok =
                                                                    (r->opaque_gpu_clear_hash ==
                                                                     r->opaque_gpu_clear_expected_hash);
                                                                munmap(rmap, PROBE_BYTES);
                                                            } else {
                                                                set_opaque_err(r, "dma-buf mmap failed");
                                                            }
                                                        }
                                                        p_vkFreeCommandBuffers(dev, pool, 1, &cb);
                                                    }
                                                    p_vkDestroyCommandPool(dev, pool, NULL);
                                                }
                                            }
                                            p_vkFreeMemory(dev, bmem, NULL);
                                        }
                                        p_vkDestroyBuffer(dev, staging, NULL);
                                    }
                                } else {
                                    set_opaque_err(r, "vkBindImageMemory failed");
                                }
                                p_vkFreeMemory(dev, mem, NULL);
                            } else {
                                set_opaque_err(r, "vkAllocateMemory(import) failed");
                            }
                            p_vkDestroyImage(dev, img, NULL);
                        } else {
                            set_opaque_err(r, "vkCreateImage(opaque) failed");
                        }
                    }
                }

                /* sync-file export test (unsignaled semaphore -> poll) */
                if (r->dev_ext_external_semaphore_fd && p_vkGetSemaphoreFdKHR) {
                    VkExportSemaphoreCreateInfo esci = {0};
                    esci.sType = VK_STRUCTURE_TYPE_EXPORT_SEMAPHORE_CREATE_INFO;
                    esci.handleTypes = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
                    VkSemaphoreCreateInfo sci = {0};
                    sci.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
                    sci.pNext = &esci;
                    VkSemaphore sem = VK_NULL_HANDLE;
                    VkResult sr = p_vkCreateSemaphore(dev, &sci, NULL, &sem);
                    if (sr == VK_SUCCESS && sem != VK_NULL_HANDLE) {
                        VkSemaphoreGetFdInfoKHR gfi = {0};
                        gfi.sType = VK_STRUCTURE_TYPE_SEMAPHORE_GET_FD_INFO_KHR;
                        gfi.semaphore = sem;
                        gfi.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
                        int sfd = -1;
                        sr = p_vkGetSemaphoreFdKHR(dev, &gfi, &sfd);
                        if (sr == VK_SUCCESS && sfd >= 0) {
                            struct pollfd pfd = {sfd, POLLIN, 0};
                            poll(&pfd, 1, 0); /* must NOT be signaled */
                            close(sfd);
                        }
                        r->sync_export_result = (int32_t)sr;
                        p_vkDestroySemaphore(dev, sem, NULL);
                    } else {
                        r->sync_export_result = (int32_t)sr;
                    }
                }
                p_vkDestroyDevice(dev, NULL);
            }
            close(buf_fd);
        } else {
            set_err(r, "dma_heap/system alloc failed");
        }
        if (heap_fd >= 0) close(heap_fd);
    }

    free(pds);
    free(iexts);
    free(dexts);
    p_vkDestroyInstance(inst, NULL);
    r->ok = 1;
    r->probe_ms = (uint32_t)(now_ms() - t0);
    return 0;
}
