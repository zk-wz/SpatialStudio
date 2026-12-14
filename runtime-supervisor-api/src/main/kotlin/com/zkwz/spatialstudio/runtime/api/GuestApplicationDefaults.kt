package com.zkwz.spatialstudio.runtime.api

object GuestApplicationDefaults {
    data class GuiWrapper(val name: String, val program: String, val officeModule: String?)

    val chromiumFlags = listOf("--alsa-input-device=default", "--ozone-platform=wayland", "--use-gl=angle", "--use-angle=vulkan", "--disable-features=Vulkan")
    val mpvOptions = listOf("vo=gpu-next", "gpu-api=vulkan", "gpu-context=waylandvk", "profile=fast", "ao=pipewire,alsa", "hwdec=no")
    const val footInitialWindowSize = "1280x800"
    const val gimpInitialWindowSize = "1720 976"
    const val gimpDockWindowHint = "keep-above"
    val guiWrappers = listOf(
        GuiWrapper("gimp", "/usr/bin/gimp", null),
        GuiWrapper("lowriter", "/usr/bin/libreoffice", "writer"),
        GuiWrapper("localc", "/usr/bin/libreoffice", "calc"),
        GuiWrapper("loimpress", "/usr/bin/libreoffice", "impress"),
        GuiWrapper("mousepad", "/usr/bin/mousepad", null),
        GuiWrapper("thunar", "/usr/bin/thunar", null)
    )
}
