/*
 * guest-vk-probe - Vulkan WSI probe for the SpatialDesktop guest (G3-A gate).
 * Clear-color-only renderpass (no shaders), FIFO present, frame-callback pacing.
 * Usage: guest-vk-probe [solid|anim|stubborn|dual|"dual stubborn"] [r g b]
 *   (defaults: solid 16 32 48)
 * Close-matrix modes (Phase 4.2 close machine, smoke-phase5-close):
 *   stubborn      - ignore xdg_toplevel.close and keep committing until
 *                   TERM/SIGKILL (the compositor escalates)
 *   dual          - one wayland connection, two toplevels + two swapchains;
 *                   each window closes normally on its own close
 *   dual stubborn - both windows ignore close; killing the client must take
 *                   down both (whole-client fault domain)
 * stdout lines are the smoke/Gate evidence surface:
 *   vk-probe start dmabuf=present|absent
 *   vk-probe device=... driver=... driverinfo=... api=...
 *   vk-probe swapchain=... fmt=... present=FIFO images=N modifier=0x...|absent
 *   vk-probe frame=60 avg_ms=16.7
 *   vk-probe close-ignored        (stubborn modes only)
 */
#define _POSIX_C_SOURCE 200809L
#include <stdint.h>
#include <stdlib.h>
#include <time.h>
#include <unistd.h>

#define VK_USE_PLATFORM_WAYLAND_KHR 1
#include <vulkan/vulkan.h>

#include "common.h"

static int64_t now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

/* per-window Vulkan state (window 0 = the probe_wl surface, window 1 =
 * a second surface on the SAME wayland connection) */
struct vk_win {
    struct wl_surface *surface;
    struct xdg_surface *xdg;
    struct xdg_toplevel *toplevel;
    VkSurfaceKHR vk_surface;
    VkSwapchainKHR swapchain;
    uint32_t sc_count;
    VkImage *images;
    VkImageView *views;
    VkFramebuffer *fbs;
    VkCommandPool pool;
    VkCommandBuffer cb;
    int running;
    uint64_t frame;
};

/* second-window xdg listeners (the same connection as the primary window;
 * the primary keeps the common.h listeners) */
static void win2_surface_configure(void *data, struct xdg_surface *s,
                                   uint32_t serial) {
    (void)data;
    xdg_surface_ack_configure(s, serial);
}

static const struct xdg_surface_listener win2_surface_listener = {
    .configure = win2_surface_configure,
};

static void win2_toplevel_configure(void *data, struct xdg_toplevel *tl,
                                    int32_t w, int32_t h,
                                    struct wl_array *states) {
    struct vk_win *win = data;
    (void)tl;
    (void)w;
    (void)h;
    (void)states;
    win->running = 1;
}

static void win2_toplevel_close(void *data, struct xdg_toplevel *tl) {
    struct vk_win *win = data;
    (void)tl;
    if (g_probe_ignore_close) {
        fprintf(stderr, "probe close-ignored\n");
    } else {
        win->running = 0;
    }
}

static const struct xdg_toplevel_listener win2_toplevel_listener = {
    .configure = win2_toplevel_configure,
    .close = win2_toplevel_close,
};

/* create the second surface/toplevel on the primary connection */
static int win2_wl_init(struct vk_win *win, struct probe_wl *host,
                        const char *title) {
    win->surface = wl_compositor_create_surface(host->compositor);
    win->xdg = xdg_wm_base_get_xdg_surface(host->wm_base, win->surface);
    xdg_surface_add_listener(win->xdg, &win2_surface_listener, win);
    win->toplevel = xdg_surface_get_toplevel(win->xdg);
    xdg_toplevel_add_listener(win->toplevel, &win2_toplevel_listener, win);
    xdg_toplevel_set_title(win->toplevel, title);
    xdg_toplevel_set_app_id(win->toplevel, "spatialdesktop.gpuprobe");
    wl_surface_commit(win->surface);
    /* the xdg configure arrives on the shared display */
    for (int i = 0; i < 100 && win->running == 0; i++) {
        if (wl_display_dispatch(host->display) < 0) return -1;
    }
    return win->running ? 0 : -1;
}

/* (win2 wayland objects are reclaimed by the connection close at process
 * exit; destroying them here would send requests on a possibly-dead socket) */

/* swapchain + views + framebuffers + command pool + command buffer for one
 * window. Returns 0 on success. */
static int vk_win_setup(VkPhysicalDevice phys, VkDevice device,
                        VkSurfaceKHR surface, uint32_t qf,
                        VkSurfaceFormatKHR sfmt, VkRenderPass render_pass,
                        uint32_t sw, uint32_t sh, struct vk_win *win) {
    win->vk_surface = surface;
    VkSurfaceCapabilitiesKHR caps;
    vkGetPhysicalDeviceSurfaceCapabilitiesKHR(phys, surface, &caps);
    if (caps.currentExtent.width != UINT32_MAX) {
        sw = caps.currentExtent.width;
        sh = caps.currentExtent.height;
    }
    uint32_t image_count = caps.minImageCount < 3 ? 3 : caps.minImageCount;
    VkSwapchainCreateInfoKHR sci = {
        .sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR,
        .surface = surface,
        .minImageCount = image_count,
        .imageFormat = sfmt.format,
        .imageColorSpace = sfmt.colorSpace,
        .imageExtent = {sw, sh},
        .imageArrayLayers = 1,
        .imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT,
        .imageSharingMode = VK_SHARING_MODE_EXCLUSIVE,
        .preTransform = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR,
        .compositeAlpha = VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR,
        .presentMode = VK_PRESENT_MODE_FIFO_KHR,
        .clipped = VK_TRUE,
    };
    if (vkCreateSwapchainKHR(device, &sci, NULL, &win->swapchain) != VK_SUCCESS) {
        fprintf(stderr, "vk-probe: vkCreateSwapchainKHR failed\n");
        return -1;
    }
    win->sc_count = 0;
    vkGetSwapchainImagesKHR(device, win->swapchain, &win->sc_count, NULL);
    win->images = calloc(win->sc_count, sizeof(*win->images));
    win->views = calloc(win->sc_count, sizeof(*win->views));
    win->fbs = calloc(win->sc_count, sizeof(*win->fbs));
    vkGetSwapchainImagesKHR(device, win->swapchain, &win->sc_count, win->images);
    for (uint32_t i = 0; i < win->sc_count; i++) {
        VkImageViewCreateInfo vci = {
            .sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO,
            .image = win->images[i],
            .viewType = VK_IMAGE_VIEW_TYPE_2D,
            .format = sfmt.format,
            .subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1},
        };
        if (vkCreateImageView(device, &vci, NULL, &win->views[i]) != VK_SUCCESS) {
            fprintf(stderr, "vk-probe: vkCreateImageView failed\n");
            return -1;
        }
    }
    for (uint32_t i = 0; i < win->sc_count; i++) {
        VkFramebufferCreateInfo fci = {
            .sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO,
            .renderPass = render_pass,
            .attachmentCount = 1,
            .pAttachments = &win->views[i],
            .width = sw,
            .height = sh,
            .layers = 1,
        };
        if (vkCreateFramebuffer(device, &fci, NULL, &win->fbs[i]) != VK_SUCCESS) {
            fprintf(stderr, "vk-probe: vkCreateFramebuffer failed\n");
            return -1;
        }
    }
    VkCommandPoolCreateInfo cpci = {
        .sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,
        .queueFamilyIndex = qf,
    };
    if (vkCreateCommandPool(device, &cpci, NULL, &win->pool) != VK_SUCCESS) {
        fprintf(stderr, "vk-probe: vkCreateCommandPool failed\n");
        return -1;
    }
    VkCommandBufferAllocateInfo cbai = {
        .sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,
        .commandPool = win->pool,
        .level = VK_COMMAND_BUFFER_LEVEL_PRIMARY,
        .commandBufferCount = 1,
    };
    if (vkAllocateCommandBuffers(device, &cbai, &win->cb) != VK_SUCCESS) {
        fprintf(stderr, "vk-probe: vkAllocateCommandBuffers failed\n");
        return -1;
    }
    printf("vk-probe swapchain-ok\n");
    fflush(stdout);
    return 0;
}

/* one frame for one window: bounded acquire + clear + present. No
 * queueWaitIdle anywhere (see the close-convergence notes below).
 * `wl` (non-NULL in single-window mode) arms the frame callback right
 * before the present's commit - the device-verified pacing order. */
static int vk_win_frame(VkDevice device, VkQueue queue, struct vk_win *win,
                        VkRenderPass render_pass, int anim, uint32_t sw,
                        uint32_t sh, float r, float g, float b,
                        struct probe_wl *wl) {
    uint32_t idx = 0;
    VkResult ar = vkAcquireNextImageKHR(device, win->swapchain, 500ull * 1000 * 1000,
                                        VK_NULL_HANDLE, VK_NULL_HANDLE, &idx);
    if (ar == VK_TIMEOUT) return 0;
    if (ar != VK_SUCCESS) {
        fprintf(stderr, "vk-probe: acquire failed (%d)\n", ar);
        return -1;
    }
    float cr = r, cg = g, cb_ = b;
    if (anim) {
        float hue = (float)(win->frame % 360) / 360.0f;
        probe_hsv_to_rgb(hue, 1.0f, 1.0f, &cr, &cg, &cb_);
    }
    VkClearValue clear;
    clear.color.float32[0] = cr;
    clear.color.float32[1] = cg;
    clear.color.float32[2] = cb_;
    clear.color.float32[3] = 1.0f;
    VkCommandBufferBeginInfo begin = {
        .sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO,
    };
    vkBeginCommandBuffer(win->cb, &begin);
    VkRenderPassBeginInfo rpbi = {
        .sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO,
        .renderPass = render_pass,
        .framebuffer = win->fbs[idx],
        .renderArea = {{0, 0}, {sw, sh}},
        .clearValueCount = 1,
        .pClearValues = &clear,
    };
    vkCmdBeginRenderPass(win->cb, &rpbi, VK_SUBPASS_CONTENTS_INLINE);
    vkCmdEndRenderPass(win->cb);
    if (vkEndCommandBuffer(win->cb) != VK_SUCCESS) {
        fprintf(stderr, "vk-probe: vkEndCommandBuffer failed\n");
        return -1;
    }
    VkSubmitInfo si = {
        .sType = VK_STRUCTURE_TYPE_SUBMIT_INFO,
        .commandBufferCount = 1,
        .pCommandBuffers = &win->cb,
    };
    if (vkQueueSubmit(queue, 1, &si, VK_NULL_HANDLE) != VK_SUCCESS) {
        fprintf(stderr, "vk-probe: submit failed\n");
        return -1;
    }
    if (wl) {
        probe_arm_frame_cb(wl);
    }
    VkPresentInfoKHR pi = {
        .sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR,
        .swapchainCount = 1,
        .pSwapchains = &win->swapchain,
        .pImageIndices = &idx,
    };
    VkResult pr = vkQueuePresentKHR(queue, &pi);
    if (pr != VK_SUCCESS && pr != VK_SUBOPTIMAL_KHR) {
        fprintf(stderr, "vk-probe: present failed (%d)\n", pr);
        return -1;
    }
    win->frame++;
    return 0;
}

int main(int argc, char **argv) {
    setvbuf(stdout, NULL, _IOLBF, 0);
    signal(SIGTERM, probe_term_handler);
    signal(SIGINT, probe_term_handler);

    /* diagnostic: MESA_VK_WSI_DEBUG tokens (sw = software WSI, linear =
     * force LINEAR modifiers) to isolate the dmabuf WSI image path */
    for (int i = 1; i < argc; i++) {
        const char *tok = argv[i];
        if (strcmp(tok, "sw") == 0 || strcmp(tok, "linear") == 0 ||
            strcmp(tok, "noshm") == 0 || strcmp(tok, "buffer") == 0) {
            setenv("MESA_VK_WSI_DEBUG", tok, 1);
            printf("vk-probe wsi-debug=%s forced\n", tok);
        }
    }
    /* close-matrix modes (launcher passes the mode as ONE argv token) */
    int dual = 0;
    if (argc > 1) {
        if (strcmp(argv[1], "stubborn") == 0) {
            g_probe_ignore_close = 1;
            argv[1] = (char *)"solid";
        } else if (strcmp(argv[1], "dual") == 0) {
            dual = 1;
            argv[1] = (char *)"solid";
        } else if (strcmp(argv[1], "dual stubborn") == 0) {
            dual = 1;
            g_probe_ignore_close = 1;
            argv[1] = (char *)"solid";
        }
    }
    int anim = 0;
    float r = 16.0f / 255.0f, g = 32.0f / 255.0f, b = 48.0f / 255.0f;
    if (probe_parse_args(argc, argv, &anim, &r, &g, &b) != 0) return 2;

    struct probe_wl st;
    if (probe_wl_init(&st, "guest-vk-probe") != 0) return 1;
    printf("vk-probe start dmabuf=%s\n", st.has_dmabuf ? "present" : "absent");

    struct vk_win wins[2];
    memset(wins, 0, sizeof(wins));
    wins[0].surface = st.surface;
    wins[0].running = st.running;
    if (dual) {
        if (win2_wl_init(&wins[1], &st, "guest-vk-probe-2") != 0) {
            fprintf(stderr, "vk-probe: second toplevel init failed\n");
            probe_wl_teardown(&st);
            return 1;
        }
    }

    /* --- instance --- */
    uint32_t iext_count = 0;
    vkEnumerateInstanceExtensionProperties(NULL, &iext_count, NULL);
    VkExtensionProperties *iexts = calloc(iext_count, sizeof(*iexts));
    vkEnumerateInstanceExtensionProperties(NULL, &iext_count, iexts);
    int has_wayland_surface = 0;
    for (uint32_t i = 0; i < iext_count; i++) {
        if (strcmp(iexts[i].extensionName, VK_KHR_WAYLAND_SURFACE_EXTENSION_NAME) == 0) {
            has_wayland_surface = 1;
            break;
        }
    }
    free(iexts);
    if (!has_wayland_surface) {
        fprintf(stderr, "vk-probe: VK_KHR_wayland_surface not available\n");
        probe_wl_teardown(&st);
        return 1;
    }

    const char *iext_names[] = {
        VK_KHR_SURFACE_EXTENSION_NAME,
        VK_KHR_WAYLAND_SURFACE_EXTENSION_NAME,
    };
    VkApplicationInfo app = {
        .sType = VK_STRUCTURE_TYPE_APPLICATION_INFO,
        .pApplicationName = "guest-vk-probe",
        .applicationVersion = 1,
        .pEngineName = "SpatialDesktop",
        .apiVersion = VK_API_VERSION_1_1,
    };
    VkInstanceCreateInfo ici = {
        .sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO,
        .pApplicationInfo = &app,
        .enabledExtensionCount = 2,
        .ppEnabledExtensionNames = iext_names,
    };
    VkInstance instance = VK_NULL_HANDLE;
    if (vkCreateInstance(&ici, NULL, &instance) != VK_SUCCESS) {
        fprintf(stderr, "vk-probe: vkCreateInstance failed\n");
        probe_wl_teardown(&st);
        return 1;
    }

    /* --- physical device: first integrated GPU, else first --- */
    uint32_t pd_count = 0;
    vkEnumeratePhysicalDevices(instance, &pd_count, NULL);
    if (pd_count == 0) {
        fprintf(stderr, "vk-probe: no physical devices\n");
        vkDestroyInstance(instance, NULL);
        probe_wl_teardown(&st);
        return 1;
    }
    VkPhysicalDevice *pds = calloc(pd_count, sizeof(*pds));
    vkEnumeratePhysicalDevices(instance, &pd_count, pds);
    VkPhysicalDevice phys = pds[0];
    for (uint32_t i = 0; i < pd_count; i++) {
        VkPhysicalDeviceProperties p;
        vkGetPhysicalDeviceProperties(pds[i], &p);
        if (p.deviceType == VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU) {
            phys = pds[i];
            break;
        }
    }
    free(pds);

    VkPhysicalDeviceDriverProperties drv = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES,
    };
    VkPhysicalDeviceProperties2 p2 = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2,
        .pNext = &drv,
    };
    vkGetPhysicalDeviceProperties2(phys, &p2);
    printf("vk-probe device=%s driver=%s driverinfo=%s api=%u.%u.%u\n",
           p2.properties.deviceName, drv.driverName, drv.driverInfo,
           VK_API_VERSION_MAJOR(p2.properties.apiVersion),
           VK_API_VERSION_MINOR(p2.properties.apiVersion),
           VK_API_VERSION_PATCH(p2.properties.apiVersion));

    /* --- queue family: graphics + present on the same family --- */
    uint32_t qf_count = 0;
    vkGetPhysicalDeviceQueueFamilyProperties(phys, &qf_count, NULL);
    VkQueueFamilyProperties *qfs = calloc(qf_count, sizeof(*qfs));
    vkGetPhysicalDeviceQueueFamilyProperties(phys, &qf_count, qfs);
    int qf = -1;
    for (uint32_t i = 0; i < qf_count; i++) {
        if (!(qfs[i].queueFlags & VK_QUEUE_GRAPHICS_BIT)) continue;
        qf = (int)i;
        break;
    }
    free(qfs);
    if (qf < 0) {
        fprintf(stderr, "vk-probe: no graphics queue family\n");
        vkDestroyInstance(instance, NULL);
        probe_wl_teardown(&st);
        return 1;
    }

    /* --- surface (window 0) + swapchain format selection --- */
    VkSurfaceKHR surface = VK_NULL_HANDLE;
    {
        VkWaylandSurfaceCreateInfoKHR wci = {
            .sType = VK_STRUCTURE_TYPE_WAYLAND_SURFACE_CREATE_INFO_KHR,
            .display = st.display,
            .surface = st.surface,
        };
        if (vkCreateWaylandSurfaceKHR(instance, &wci, NULL, &surface) != VK_SUCCESS) {
            fprintf(stderr, "vk-probe: vkCreateWaylandSurfaceKHR failed\n");
            vkDestroyInstance(instance, NULL);
            probe_wl_teardown(&st);
            return 1;
        }
    }

    uint32_t fmt_count = 0;
    vkGetPhysicalDeviceSurfaceFormatsKHR(phys, surface, &fmt_count, NULL);
    VkSurfaceFormatKHR *fmts = calloc(fmt_count, sizeof(*fmts));
    vkGetPhysicalDeviceSurfaceFormatsKHR(phys, surface, &fmt_count, fmts);
    VkSurfaceFormatKHR sfmt = fmts[0];
    for (uint32_t i = 0; i < fmt_count; i++) {
        if (fmts[i].format == VK_FORMAT_B8G8R8A8_UNORM) {
            sfmt = fmts[i];
            break;
        }
    }
    free(fmts);

    {
        uint32_t pm_count = 0;
        vkGetPhysicalDeviceSurfacePresentModesKHR(phys, surface, &pm_count, NULL);
        VkPresentModeKHR *pms = calloc(pm_count, sizeof(*pms));
        vkGetPhysicalDeviceSurfacePresentModesKHR(phys, surface, &pm_count, pms);
        int fifo_ok = 0;
        for (uint32_t i = 0; i < pm_count; i++) {
            if (pms[i] == VK_PRESENT_MODE_FIFO_KHR) {
                fifo_ok = 1;
                break;
            }
        }
        free(pms);
        if (!fifo_ok) {
            fprintf(stderr, "vk-probe: FIFO present mode unavailable\n");
            vkDestroySurfaceKHR(instance, surface, NULL);
            vkDestroyInstance(instance, NULL);
            probe_wl_teardown(&st);
            return 1;
        }
    }

    /* --- device extensions --- */
    uint32_t dext_count = 0;
    vkEnumerateDeviceExtensionProperties(phys, NULL, &dext_count, NULL);
    VkExtensionProperties *dexts = calloc(dext_count, sizeof(*dexts));
    vkEnumerateDeviceExtensionProperties(phys, NULL, &dext_count, dexts);
    int has_mod_ext = 0, has_fd_ext = 0, has_dmabuf_ext = 0;
    for (uint32_t i = 0; i < dext_count; i++) {
        if (strcmp(dexts[i].extensionName,
                   VK_EXT_IMAGE_DRM_FORMAT_MODIFIER_EXTENSION_NAME) == 0) {
            has_mod_ext = 1;
        } else if (strcmp(dexts[i].extensionName,
                          VK_KHR_EXTERNAL_MEMORY_FD_EXTENSION_NAME) == 0) {
            has_fd_ext = 1;
        } else if (strcmp(dexts[i].extensionName,
                          VK_EXT_EXTERNAL_MEMORY_DMA_BUF_EXTENSION_NAME) == 0) {
            has_dmabuf_ext = 1;
        }
    }
    free(dexts);
    /* Device extensions required for the dmabuf WSI path: swapchain (core
     * WSI), drm format modifier (layout negotiation) and external-memory fd
     * (dma-buf export: without it Turnip's WSI calls a NULL dispatch entry
     * and the client dies with SIGBUS - Phase 4.1 device fact). */
    const char *dext_names[4];
    uint32_t dext_n = 1;
    dext_names[0] = VK_KHR_SWAPCHAIN_EXTENSION_NAME;
    if (has_mod_ext) {
        dext_names[dext_n++] = VK_EXT_IMAGE_DRM_FORMAT_MODIFIER_EXTENSION_NAME;
    }
    if (has_fd_ext) {
        dext_names[dext_n++] = VK_KHR_EXTERNAL_MEMORY_FD_EXTENSION_NAME;
    }
    if (has_dmabuf_ext) {
        dext_names[dext_n++] = VK_EXT_EXTERNAL_MEMORY_DMA_BUF_EXTENSION_NAME;
    }
    float prio = 1.0f;
    VkDeviceQueueCreateInfo dqci = {
        .sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,
        .queueFamilyIndex = (uint32_t)qf,
        .queueCount = 1,
        .pQueuePriorities = &prio,
    };
    VkDeviceCreateInfo dci = {
        .sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,
        .queueCreateInfoCount = 1,
        .pQueueCreateInfos = &dqci,
        .enabledExtensionCount = dext_n,
        .ppEnabledExtensionNames = dext_names,
    };
    VkDevice device = VK_NULL_HANDLE;
    if (vkCreateDevice(phys, &dci, NULL, &device) != VK_SUCCESS) {
        fprintf(stderr, "vk-probe: vkCreateDevice failed\n");
        vkDestroySurfaceKHR(instance, surface, NULL);
        vkDestroyInstance(instance, NULL);
        probe_wl_teardown(&st);
        return 1;
    }
    VkQueue queue;
    vkGetDeviceQueue(device, (uint32_t)qf, 0, &queue);
    printf("vk-probe device-created\n");
    fflush(stdout);

    /* --- swapchain (window 0) --- */
    VkSurfaceCapabilitiesKHR caps;
    vkGetPhysicalDeviceSurfaceCapabilitiesKHR(phys, surface, &caps);
    printf("vk-probe surface-caps-ok\n");
    fflush(stdout);
    uint32_t sw = (uint32_t)st.width, sh = (uint32_t)st.height;
    if (caps.currentExtent.width != UINT32_MAX) {
        sw = caps.currentExtent.width;
        sh = caps.currentExtent.height;
    }
    printf("vk-probe swapchain-create fmt=%d extent=%ux%u\n", sfmt.format, sw, sh);
    fflush(stdout);

    VkAttachmentDescription att = {
        .format = sfmt.format,
        .samples = VK_SAMPLE_COUNT_1_BIT,
        .loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR,
        .storeOp = VK_ATTACHMENT_STORE_OP_STORE,
        .stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE,
        .stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE,
        .initialLayout = VK_IMAGE_LAYOUT_UNDEFINED,
        .finalLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
    };
    VkAttachmentReference att_ref = {0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
    VkSubpassDescription sub = {
        .pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS,
        .colorAttachmentCount = 1,
        .pColorAttachments = &att_ref,
    };
    VkRenderPassCreateInfo rpci = {
        .sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO,
        .attachmentCount = 1,
        .pAttachments = &att,
        .subpassCount = 1,
        .pSubpasses = &sub,
    };
    VkRenderPass render_pass = VK_NULL_HANDLE;
    if (vkCreateRenderPass(device, &rpci, NULL, &render_pass) != VK_SUCCESS) {
        fprintf(stderr, "vk-probe: vkCreateRenderPass failed\n");
        return 1;
    }

    if (vk_win_setup(phys, device, surface, (uint32_t)qf, sfmt, render_pass,
                     sw, sh, &wins[0]) != 0) {
        return 1;
    }
    {
        /* window 0 modifier evidence (unchanged from the G3-A gate) */
        uint32_t sc_count = wins[0].sc_count;
        if (has_mod_ext) {
            PFN_vkGetImageDrmFormatModifierPropertiesEXT get_mod =
                (PFN_vkGetImageDrmFormatModifierPropertiesEXT)
                    vkGetDeviceProcAddr(device, "vkGetImageDrmFormatModifierPropertiesEXT");
            if (get_mod) {
                VkImageDrmFormatModifierPropertiesEXT mp = {
                    .sType = VK_STRUCTURE_TYPE_IMAGE_DRM_FORMAT_MODIFIER_PROPERTIES_EXT,
                };
                if (get_mod(device, wins[0].images[0], &mp) == VK_SUCCESS) {
                    printf("vk-probe swapchain fmt=%d present=FIFO images=%u modifier=0x%llx\n",
                           sfmt.format, sc_count, (unsigned long long)mp.drmFormatModifier);
                } else {
                    printf("vk-probe swapchain fmt=%d present=FIFO images=%u modifier=query-failed\n",
                           sfmt.format, sc_count);
                }
            } else {
                printf("vk-probe swapchain fmt=%d present=FIFO images=%u modifier=absent\n",
                       sfmt.format, sc_count);
            }
        } else {
            printf("vk-probe swapchain fmt=%d present=FIFO images=%u modifier=absent\n",
                   sfmt.format, sc_count);
        }
        printf("vk-probe swapchain-images=%u\n", sc_count);
        fflush(stdout);
    }

    if (dual) {
        VkSurfaceKHR surface2 = VK_NULL_HANDLE;
        VkWaylandSurfaceCreateInfoKHR wci = {
            .sType = VK_STRUCTURE_TYPE_WAYLAND_SURFACE_CREATE_INFO_KHR,
            .display = st.display,
            .surface = wins[1].surface,
        };
        if (vkCreateWaylandSurfaceKHR(instance, &wci, NULL, &surface2) != VK_SUCCESS) {
            fprintf(stderr, "vk-probe: vkCreateWaylandSurfaceKHR(2) failed\n");
            return 1;
        }
        if (vk_win_setup(phys, device, surface2, (uint32_t)qf, sfmt, render_pass,
                         sw, sh, &wins[1]) != 0) {
            return 1;
        }
    }

    /* --- frame loop --- */
    int64_t acc_ms = 0;
    int64_t samples = 0;
    printf("vk-probe frame-loop-start\n");
    fflush(stdout);

    /* Close convergence is the hard part of this loop (device-verified):
     * - Mesa's FIFO present throttles on the dmabuf release fence with an
     *   infinite wait; the fence is signaled by release events on Mesa's
     *   private event queue, which only Mesa's own dispatch processes.
     *   The frame callback below keeps <=3 presents in flight, so each
     *   image's release is dispatched by an intermediate acquire before
     *   that image is presented again - the throttle never deadlocks.
     * - The acquire uses a bounded timeout: after CLOSE_WINDOW the
     *   compositor stops its pacing, Mesa's acquire would otherwise block
     *   forever and the close event could never be dispatched.
     * - The frame callback is armed BEFORE the present's commit (collected
     *   on this same frame); probe_wait_frame dispatches all queues, so the
     *   xdg_toplevel.close event (default queue) and Mesa's release events
     *   (WSI queue) both make progress while waiting. */
    while (1) {
        probe_dispatch_events(&st);
        wins[0].running = st.running;
        int any_running = dual ? (wins[0].running || wins[1].running) : wins[0].running;
        if (!any_running || g_probe_term) break;

        int64_t t0 = now_ms();
        int frames_this_tick = 0;
        for (int i = 0; i < (dual ? 2 : 1); i++) {
            if (!wins[i].running) continue;
            if (vk_win_frame(device, queue, &wins[i], render_pass, anim, sw, sh,
                             r, g, b, dual ? NULL : &st) != 0) {
                fprintf(stderr, "vk-probe: window %d frame failed\n", i);
                wins[i].running = 0;
                continue;
            }
            frames_this_tick++;
        }
        if (frames_this_tick == 0) continue;

        /* single-window mode keeps the device-verified frame-callback pacing
         * (the callback is armed before the present's commit inside
         * vk_win_frame; it fires on this frame). Dual mode skips the wait:
         * the bounded acquire + dispatch keep close-responsive without it. */
        if (!dual) {
            if (probe_wait_frame(&st) < 0) break;
        }

        int64_t dt = now_ms() - t0;
        acc_ms += dt;
        samples++;
        uint64_t total = wins[0].frame + wins[1].frame;
        static uint64_t next_report = 60;
        if (total >= next_report) {
            printf("vk-probe frame=%llu avg_ms=%.1f\n",
                   (unsigned long long)total, (double)acc_ms / (double)samples);
            acc_ms = 0;
            samples = 0;
            next_report = total + 60;
        }
    }

    printf("vk-probe exit frames=%llu\n",
           (unsigned long long)(wins[0].frame + wins[1].frame));
    fflush(stdout);

    /* --- exit path ---
     * After CLOSE_WINDOW the compositor stops releasing dmabufs, so any
     * present-bound wait (vkDeviceWaitIdle, vkDestroyDevice's implicit
     * queue wait) can block forever (device fact: orphan probe stuck in
     * futex_wait). Destroy the swapchains (abandons outstanding presents)
     * and exit: the kernel reclaims the KGSL context with the process and
     * the compositor releases its dmabuf refs when the connection drops. */
    for (int i = 0; i < (dual ? 2 : 1); i++) {
        if (wins[i].swapchain) {
            vkDestroySwapchainKHR(device, wins[i].swapchain, NULL);
        }
    }
    return 0;
}
