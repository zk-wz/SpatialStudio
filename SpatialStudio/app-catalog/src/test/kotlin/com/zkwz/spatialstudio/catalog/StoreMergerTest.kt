package com.zkwz.spatialstudio.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StoreMergerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val generation = CatalogGeneration.EMPTY.copy(locale = "zh_CN")

    @Test fun `local categories and names never grant supply membership`() {
        val local = listOf(
            launcher("vim", "vim.desktop", "Vim").copy(packageName = "vim", terminal = true, categories = listOf("Development")),
            launcher("custom", "custom.desktop", "Firefox").copy(packageName = "custom", categories = listOf("Office")),
        )
        val snapshot = StoreMerger.merge(emptyList(), emptySet(), local, emptyList(), "zh_CN", generation)
        assertTrue(snapshot.installed.all { it.source == StoreSource.LOCAL && it.storeCategory == StoreCategory.OTHER })
        val all = StoreLibrary.filter(snapshot, "", StoreCategory.ALL)
        assertEquals(setOf("vim.desktop", "custom.desktop"), all.map { it.desktopId }.toSet())
        assertEquals(all, StoreLibrary.filter(snapshot, "", StoreCategory.OTHER))
    }

    @Test fun `exact supplied identity remains official offline but same package extras and foreign owners do not`() {
        val supplied = launcher("editor", "editor.desktop", "Editor").copy(packageName = "editor", categories = listOf("Office"), validation = ValidationStatus.VERIFIED)
        val extra = supplied.copy(desktopId = "editor-helper.desktop", validation = ValidationStatus.UNVERIFIED)
        val foreign = supplied.copy(packageName = "foreign", validation = ValidationStatus.UNVERIFIED)
        val offline = StoreMerger.merge(emptyList(), emptySet(), listOf(supplied, extra), listOf(supplied), "en_US", generation, catalogAvailable = false)
        assertEquals(setOf("editor.desktop", "editor-helper.desktop"),
            StoreLibrary.filter(offline, "", StoreCategory.ALL).map { it.desktopId }.toSet())
        assertEquals(listOf("editor-helper.desktop"), StoreLibrary.filter(offline, "", StoreCategory.OTHER).map { it.desktopId })
        val unrelated = StoreMerger.merge(emptyList(), emptySet(), listOf(foreign), listOf(supplied), "en_US", generation).installed.single()
        assertEquals(StoreSource.LOCAL, unrelated.source)
        assertEquals(StoreCategory.OTHER, unrelated.storeCategory)
        assertEquals(ValidationStatus.UNVERIFIED, unrelated.validation)
    }

    @Test fun `center open policy preserves install verification and exact file launcher`() {
        val component = parseFixture().single { it.componentId == "org.xfce.mousepad" }
        val entry = launcher("org.xfce.mousepad", "org.xfce.mousepad.desktop", "Mousepad").copy(packageName = "mousepad")
        val policy = StoreOpenPolicy(entry.desktopId, "mousepad", false)
        fun state(installed: Boolean, online: Boolean = true, policyValue: StoreOpenPolicy = policy) =
            StoreMerger.merge(listOf(component), setOf("mousepad"), if (installed) listOf(entry) else emptyList(),
                curatedMousepad(), "zh_CN", generation, catalogAvailable = online, openPolicies = listOf(policyValue))
        val before = state(false).discover.single()
        assertFalse(before.openFromCenter)
        assertTrue(before.installable)
        assertEquals(StoreAction.INSTALL, before.action)
        val openSnapshot = state(true, policyValue = policy.copy(openFromCenter = true))
        val stale = openSnapshot.installed.single()
        for (online in listOf(true, false)) {
            val current = state(true, online)
            for (card in current.installed + current.discover) {
                assertFalse(card.openFromCenter)
                assertFalse(card.launchable)
                assertEquals(StoreAction.NONE, card.action)
                assertNull(card.disabledReason)
                assertEquals(stale.validation, card.validation)
            }
            val catalog = CatalogSnapshot(listOf(entry), emptyList(), 1)
            assertNull(StoreLaunchResolver.resolve(stale, current, catalog))
            assertEquals(entry, catalog.installed.single())
        }
        assertTrue(state(true, policyValue = policy.copy(packageName = "unrelated")).installed.single().launchable)
    }

    @Test fun `reviewed application keeps verification only for its installed package version`() {
        val imv = launcher("imv", "imv.desktop", "imv").copy(packageName = "imv")
        val reviewed = imv.copy(validation = ValidationStatus.VERIFIED)
        val presentation = StorePresentation("imv.desktop", "imv", "5.0.1-3", "图片查看器", "")
        fun state(version: String?) = StoreMerger.merge(emptyList(), emptySet(), listOf(imv), listOf(reviewed),
            "zh_CN", generation, presentations = listOf(presentation),
            installedVersions = version?.let { mapOf("imv" to it) }.orEmpty()).installed.single()
        assertEquals(ValidationStatus.VERIFIED, state("5.0.1-3").validation)
        assertEquals(ValidationStatus.UNVERIFIED, state("5.0.1-4").validation)
        assertEquals(ValidationStatus.UNVERIFIED, state(null).validation)
        assertEquals(StoreAction.OPEN, state("5.0.1-4").action)
    }

    @Test fun `curated social category applies to installed vendor desktop even offline`() {
        val qq = launcher("qq", "qq.desktop", "QQ").copy(packageName = "linuxqq", categories = listOf("Network"))
        val curated = qq.copy(categories = listOf("Network", "InstantMessaging"))
        val snapshot = StoreMerger.merge(emptyList(), emptySet(), listOf(qq), listOf(curated),
            "zh_CN", generation, catalogAvailable = false)
        assertEquals(StoreCategory.SOCIAL, snapshot.installed.single().storeCategory)
        val unknown = qq.copy(desktopId = "unknown.desktop", packageName = "unknown")
        val local = StoreMerger.merge(emptyList(), emptySet(), listOf(unknown), listOf(curated),
            "zh_CN", generation).installed.single()
        assertEquals(StoreCategory.OTHER, local.storeCategory)
    }

    @Test fun `provided copy supplies summary version and optional usage even offline`() {
        val imv = launcher("imv", "imv.desktop", "imv").copy(packageName = "imv")
        val copy = StorePresentation("imv.desktop", "imv", "5.0.1-3", "轻量级图片查看器", "  第一行\n第二行  ", "  管理员的详细简介  ", notice = "  独立详情提示  ")
        val snap = StoreMerger.merge(emptyList(), emptySet(), listOf(imv), listOf(imv), "zh_CN", generation,
            catalogAvailable = false, presentations = listOf(copy), installedVersions = mapOf("imv" to "5.0.1-4"))
        val card = snap.installed.single()
        assertEquals("轻量级图片查看器", card.summary)
        assertEquals("管理员的详细简介", card.description)
        assertEquals("独立详情提示", card.notice)
        assertEquals("5.0.1-4", card.version)
        assertEquals("第一行\n第二行", card.usageInstructions)
        assertEquals(StoreAction.OPEN, card.action)
        assertEquals(ValidationStatus.UNVERIFIED, card.validation)
        val empty = StoreMerger.merge(emptyList(), emptySet(), listOf(imv), listOf(imv), "zh_CN", generation,
            presentations = listOf(copy.copy(usageInstructions = " \n "))).installed.single()
        assertEquals("", empty.usageInstructions)
    }

    @Test fun `software version follows exact installed package without changing transaction identity`() {
        val browser = launcher("firefox", "firefox.desktop", "Firefox").copy(packageName = "firefox")
        val presentation = StorePresentation("firefox.desktop", "firefox", "157.0.1-2", "浏览器", "",
            softwareVersions = mapOf("157.0-2" to "157.0", "157.0.1-2" to "157.0.1"))
        fun installed(version: String, entry: AppEntry = browser) = StoreMerger.merge(emptyList(), emptySet(),
            listOf(entry), listOf(browser), "zh_CN", generation, presentations = listOf(presentation),
            installedVersions = mapOf(entry.packageName!! to version)).installed.single()
        assertEquals("157.0-2", installed("157.0-2").version)
        assertEquals("157.0", installed("157.0-2").softwareVersion)
        assertEquals("157.0.1", installed("157.0.1-2").softwareVersion)
        assertNull(installed("158.0-1").softwareVersion)
        assertNull(installed("157.0-2", browser.copy(packageName = "other")).softwareVersion)
    }

    @Test fun `presentation requires matching desktop and package and also applies to discovery`() {
        val component = parseFixture().single { it.componentId == "org.xfce.mousepad" }
        val copy = StorePresentation("org.xfce.mousepad.desktop", "mousepad", "0.7.0-1", "手写简介", "", "管理员编辑的功能介绍",
            notice = "独立详情提示", launchNotice = "启动需要等待", resourceIntensive = true)
        val snap = StoreMerger.merge(listOf(component), setOf("mousepad"), emptyList(), curatedMousepad(), "zh_CN", generation,
            presentations = listOf(copy))
        assertEquals("手写简介", snap.discover.single().summary)
        assertEquals("管理员编辑的功能介绍", snap.discover.single().description)
        assertEquals("独立详情提示", snap.discover.single().notice)
        assertEquals("启动需要等待", snap.discover.single().launchNotice)
        assertTrue(snap.discover.single().resourceIntensive)
        assertEquals("0.7.0-1", snap.discover.single().version)
        val unrelated = launcher("other", "org.xfce.mousepad.desktop", "Other").copy(packageName = "other")
        val other = StoreMerger.merge(emptyList(), emptySet(), listOf(unrelated), emptyList(), "zh_CN", generation,
            presentations = listOf(copy)).installed.single()
        assertNull(other.version)
        assertNotEquals("管理员编辑的功能介绍", other.description)
        assertEquals("", other.usageInstructions)
        assertEquals("", other.notice)
        assertEquals("", other.launchNotice)
        assertFalse(other.resourceIntensive)
        val local = StoreMerger.merge(emptyList(), emptySet(), listOf(unrelated), emptyList(), "zh_CN", generation,
            installedVersions = mapOf("other" to "1.0-1")).installed.single()
        assertEquals("1.0-1", local.version)
    }

    @Test fun `community notice and public name belong only to matching supplied entry`() {
        val launcher = launcher("vesktop", "vesktop.desktop", "Vesktop").copy(packageName = "vesktop")
        val copy = StorePresentation("vesktop.desktop", "vesktop", "1.6.7-2", "语音与聊天", "",
            "社区交流", name = "Discord", communityClient = true)
        val supplied = StoreMerger.merge(emptyList(), emptySet(), listOf(launcher), listOf(launcher),
            "zh_CN", generation, presentations = listOf(copy)).installed.single()
        assertEquals("Discord", supplied.name)
        assertTrue(supplied.communityClient)
        val unrelated = StoreMerger.merge(emptyList(), emptySet(), listOf(launcher.copy(packageName = "other")),
            emptyList(), "zh_CN", generation, presentations = listOf(copy)).installed.single()
        assertEquals("Vesktop", unrelated.name)
        assertFalse(unrelated.communityClient)
    }

    @Test fun `suite extra entry does not borrow another desktops verified policy`() {
        val main = launcher("suite-main","suite-main.desktop","Main").copy(packageName="suite",validation=ValidationStatus.VERIFIED)
        val extra = launcher("suite-extra","suite-extra.desktop","Extra").copy(packageName="suite")
        val snap = StoreMerger.merge(emptyList(),emptySet(),listOf(extra),listOf(main),"zh_CN",generation)
        assertEquals(ValidationStatus.UNVERIFIED,snap.installed.single().validation)
    }

    @Test
    fun `blender missing from arm list has no install action`() {
        val components = parseFixture()
        val arm = loadArmNames()
        val snap = StoreMerger.merge(components, arm, emptyList(), emptyList(), "zh_CN", generation)
        assertTrue(snap.discover.none { it.componentId == "org.blender.Blender" })
        assertTrue(snap.discover.none { "blender" in it.packageNames && it.action == StoreAction.INSTALL })
    }

    @Test
    fun `mousepad install then remains in discover as open`() {
        val components = parseFixture()
        val arm = loadArmNames()
        val mousepadDesktop = "org.xfce.mousepad.desktop"
        val before = StoreMerger.merge(components, arm, emptyList(), curatedMousepad(), "zh_CN", generation)
        val card = before.discover.single { it.componentId == "org.xfce.mousepad" }
        assertFalse(card.installed)
        assertFalse(card.launchable)
        assertTrue(card.installable)
        assertEquals(StoreAction.INSTALL, card.action)

        val launcher = AppEntry(
            appId = "org.xfce.mousepad",
            desktopId = mousepadDesktop,
            source = AppSource.DISCOVERED,
            name = "Mousepad",
            comment = "",
            icon = "",
            argv = listOf("/usr/bin/mousepad"),
            workingDir = null,
            env = emptyMap(),
            terminal = false,
            backend = BackendPolicy.NATIVE_WAYLAND,
            validation = ValidationStatus.VERIFIED,
            multiInstance = true,
            backgroundAllowed = false,
            packageName = "mousepad",
            categories = emptyList(),
            noDisplay = false,
            hidden = false,
            tryExec = "/usr/bin/mousepad",
        )
        val after = StoreMerger.merge(components, arm, listOf(launcher), curatedMousepad(), "zh_CN", generation)
        val installedCard = after.discover.single { it.componentId == "org.xfce.mousepad" }
        assertTrue(installedCard.installed)
        assertTrue(installedCard.launchable)
        assertFalse(installedCard.installable)
        assertEquals(StoreAction.OPEN, installedCard.action)
        assertTrue(after.installed.any { it.desktopId == mousepadDesktop })
        assertNotEquals(installedCard.installed, installedCard.installable)
    }

    @Test
    fun `thunar and bulk rename stay as two installed launchers`() {
        val components = parseFixture()
        val arm = loadArmNames()
        val launchers = listOf(
            launcher("thunar", "thunar.desktop", "Thunar"),
            launcher("thunar-bulk-rename", "thunar-bulk-rename.desktop", "Bulk Rename"),
        )
        val snap = StoreMerger.merge(components, arm, launchers, emptyList(), "zh_CN", generation)
        assertEquals(1, snap.discover.count { it.componentId == "org.xfce.thunar" })
        assertEquals(1, snap.discover.count { it.componentId == "thunar-bulk-rename.desktop" })
        assertEquals(
            setOf("thunar.desktop", "thunar-bulk-rename.desktop"),
            snap.installed.map { it.desktopId }.toSet(),
        )
    }

    @Test
    fun `imv desktop without appstream stays installed`() {
        val components = parseFixture()
        val arm = loadArmNames()
        val imv = launcher("imv", "imv.desktop", "imv")
        val snap = StoreMerger.merge(components, arm, listOf(imv), emptyList(), "zh_CN", generation)
        assertTrue(snap.discover.none { it.desktopId == "imv.desktop" || it.appId == "imv" })
        val installed = snap.installed.single { it.desktopId == "imv.desktop" }
        assertTrue(installed.installed)
        assertEquals(StoreAction.OPEN, installed.action)
        assertNull(installed.componentId)
    }

    @Test
    fun `incompatible and xwayland disable install and open`() {
        val component = parseFixture().single { it.componentId == "org.xfce.mousepad" }
        val bad = AppEntry(
            appId = "org.xfce.mousepad",
            desktopId = "org.xfce.mousepad.desktop",
            source = AppSource.CURATED,
            name = "Mousepad",
            comment = "",
            icon = "",
            argv = listOf("/usr/bin/mousepad"),
            workingDir = null,
            env = emptyMap(),
            terminal = false,
            backend = BackendPolicy.XWAYLAND_REQUIRED,
            validation = ValidationStatus.INCOMPATIBLE,
            multiInstance = true,
            backgroundAllowed = false,
            packageName = "mousepad",
            categories = emptyList(),
            noDisplay = false,
            hidden = false,
            tryExec = null,
        )
        val snap = StoreMerger.merge(
            listOf(component),
            setOf("mousepad"),
            emptyList(),
            listOf(bad),
            "zh_CN",
            generation,
        )
        val card = snap.discover.single()
        assertEquals(StoreAction.NONE, card.action)
        assertFalse(card.installable)
        assertFalse(card.launchable)
        assertEquals("incompatible", card.disabledReason)
    }

    @Test
    fun `acme without chinese keeps original name`() {
        val acme = parseFixture().single { it.componentId == "acme.desktop" }
        val snap = StoreMerger.merge(listOf(acme), setOf("plan9port"), emptyList(), emptyList(), "zh_CN", generation)
        assertEquals("Acme", snap.discover.single().name)
    }

    @Test
    fun `curated requires both package and exact launchable identity`() {
        val components = parseFixture()
        val arm = loadArmNames()
        val curated = listOf(
            curated("org.xfce.mousepad", "org.xfce.mousepad.desktop", "mousepad", ValidationStatus.UNVERIFIED),
            curated("thunar", "thunar.desktop", "thunar", ValidationStatus.UNVERIFIED),
            curated("gimp", "gimp.desktop", "gimp", ValidationStatus.UNVERIFIED),
            curated("mpv", "mpv.desktop", "mpv", ValidationStatus.UNVERIFIED),
            curated("imv", "imv.desktop", "imv", ValidationStatus.UNVERIFIED),
        )
        val snap = StoreMerger.merge(components, arm, emptyList(), curated, "zh_CN", generation)

        val mousepad = snap.discover.single { it.componentId == "org.xfce.mousepad" }
        assertEquals(ValidationStatus.UNVERIFIED, mousepad.validation)
        assertEquals("org.xfce.mousepad", mousepad.appId)
        assertEquals("org.xfce.mousepad.desktop", mousepad.desktopId)

        val thunar = snap.discover.single { it.componentId == "org.xfce.thunar" }
        assertEquals(ValidationStatus.UNVERIFIED, thunar.validation)
        assertEquals("thunar", thunar.appId)
        assertEquals("thunar.desktop", thunar.desktopId)

        val bulk = snap.discover.single { it.componentId == "thunar-bulk-rename.desktop" }
        assertEquals(ValidationStatus.UNVERIFIED, bulk.validation)
        assertEquals("thunar-bulk-rename", bulk.appId)
        assertEquals("thunar-bulk-rename.desktop", bulk.desktopId)

        val gimp = snap.discover.single { it.componentId == "org.gimp.GIMP" }
        assertEquals(ValidationStatus.UNVERIFIED, gimp.validation)
        assertEquals("gimp", gimp.appId)
        assertEquals("gimp.desktop", gimp.desktopId)

        val mpv = snap.discover.single { it.componentId == "io.mpv.mpv" }
        assertEquals(ValidationStatus.UNVERIFIED, mpv.validation)
        assertEquals("mpv", mpv.appId)
        assertEquals("mpv.desktop", mpv.desktopId)

        val foot = snap.discover.single { it.componentId == "foot.desktop" }
        assertEquals(ValidationStatus.UNVERIFIED, foot.validation)
        val chromium = snap.discover.single { it.componentId == "chromium.desktop" }
        assertEquals(ValidationStatus.UNVERIFIED, chromium.validation)
        val acme = snap.discover.single { it.componentId == "acme.desktop" }
        assertEquals(ValidationStatus.UNVERIFIED, acme.validation)

        assertTrue(snap.discover.none { it.appId == "imv" || it.desktopId == "imv.desktop" })
        assertTrue(snap.discover.none { it.componentId == "org.blender.Blender" })
    }

    @Test
    fun `category mapping uses first stable hit`() {
        assertEquals(StoreCategory.OFFICE, StoreCategory.map(listOf("Office", "TextEditor")))
        assertEquals(StoreCategory.DEVELOPMENT, StoreCategory.map(listOf("Development", "IDE")))
        assertEquals(StoreCategory.GRAPHICS, StoreCategory.map(listOf("Graphics", "Photography")))
        assertEquals(StoreCategory.MEDIA, StoreCategory.map(listOf("AudioVideo", "Player")))
        assertEquals(StoreCategory.DEVELOPMENT, StoreCategory.map(listOf("Education")))
        assertEquals(StoreCategory.TOOLS, StoreCategory.map(listOf("System", "Utility")))
        assertEquals(StoreCategory.TOOLS, StoreCategory.map(listOf("Network", "WebBrowser")))
    }

    @Test
    fun `discover open uses installed alternative rather than missing first desktop`() {
        val component = parseFixture().first { it.componentId == "org.xfce.mousepad" }
            .copy(launchableDesktopIds = linkedSetOf("missing.desktop", "second.desktop"))
        val entry = launcher("shared", "second.desktop", "Second").copy(packageName = "mousepad")
        val store = StoreMerger.merge(listOf(component), loadArmNames(), listOf(entry),
            emptyList(), "zh_CN", generation)
        val card = store.discover.single()
        assertEquals("second.desktop", card.desktopId)
        assertEquals(entry, StoreLaunchResolver.resolve(card, store, CatalogSnapshot(listOf(entry), emptyList(), 1)))
    }

    @Test
    fun `exact desktop wins over earlier app id alias and absent entry never falls back`() {
        val first = launcher("shared", "first.desktop", "First")
        val second = launcher("shared", "second.desktop", "Second")
        val entries = listOf(first, second)
        val store = StoreMerger.merge(emptyList(), emptySet(), entries, emptyList(), "zh_CN", generation)
        val card = store.installed.single { it.desktopId == second.desktopId }
        val catalog = CatalogSnapshot(entries, emptyList(), 1)
        assertEquals(second, StoreLaunchResolver.resolve(card, store, catalog))
        assertNull(StoreLaunchResolver.resolve(card, store, catalog.copy(installed = listOf(first), discover = listOf(second))))
        assertNull(StoreLaunchResolver.resolve(card, store, catalog.copy(installed = entries + second)))
        assertNull(StoreLaunchResolver.resolve(card, store, catalog.copy(installed = listOf(first, second.copy(hidden = true)))))
        assertNull(StoreLaunchResolver.resolve(card.copy(action = StoreAction.INSTALL), store, catalog))
        assertNull(StoreLaunchResolver.resolve(card, store.copy(installed = store.installed.map {
            if (it.id == card.id) it.copy(launchable = false, action = StoreAction.NONE) else it
        }), catalog))
        assertNull(StoreLaunchResolver.resolve(card, store.copy(installed = store.installed.map {
            if (it.id == card.id) it.copy(desktopId = "replacement.desktop") else it
        }), catalog))
    }

    private fun parseFixture(): List<StoreComponent> {
        val dest = tmp.newFile("extra-fixture.xml.gz")
        javaClass.classLoader.getResourceAsStream("appstream/extra-fixture.xml.gz")!!.use { input ->
            dest.outputStream().use { input.copyTo(it) }
        }
        val parsed = AppStreamParser.parseGzipFile(dest)
        assertNull(parsed.error)
        return parsed.components
    }

    private fun loadArmNames(): Set<String> {
        val dest = tmp.newFile("arm-sync-names-v1.txt")
        javaClass.classLoader.getResourceAsStream("appstream/arm-sync-names-v1.txt")!!.use { input ->
            dest.outputStream().use { input.copyTo(it) }
        }
        return dest.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
    }

    private fun curatedMousepad(): List<AppEntry> = listOf(
        AppEntry(
            appId = "org.xfce.mousepad",
            desktopId = "org.xfce.mousepad.desktop",
            source = AppSource.CURATED,
            name = "Mousepad 文本编辑器",
            comment = "",
            icon = "",
            argv = listOf("/usr/local/bin/mousepad"),
            workingDir = null,
            env = emptyMap(),
            terminal = false,
            backend = BackendPolicy.NATIVE_WAYLAND,
            validation = ValidationStatus.VERIFIED,
            multiInstance = true,
            backgroundAllowed = false,
            packageName = "mousepad",
            categories = listOf("Office", "TextEditor"),
            noDisplay = false,
            hidden = false,
            tryExec = "/usr/local/bin/mousepad",
        ),
    )

    private fun curated(
        appId: String,
        desktopId: String,
        packageName: String,
        validation: ValidationStatus,
    ): AppEntry = AppEntry(
        appId = appId,
        desktopId = desktopId,
        source = AppSource.CURATED,
        name = appId,
        comment = "",
        icon = "",
        argv = listOf("/usr/bin/$packageName"),
        workingDir = null,
        env = emptyMap(),
        terminal = false,
        backend = BackendPolicy.NATIVE_WAYLAND,
        validation = validation,
        multiInstance = true,
        backgroundAllowed = false,
        packageName = packageName,
        categories = emptyList(),
        noDisplay = false,
        hidden = false,
        tryExec = null,
    )

    private fun launcher(appId: String, desktopId: String, name: String): AppEntry = AppEntry(
        appId = appId,
        desktopId = desktopId,
        source = AppSource.DISCOVERED,
        name = name,
        comment = "",
        icon = "",
        argv = listOf("/usr/bin/$appId"),
        workingDir = null,
        env = emptyMap(),
        terminal = false,
        backend = BackendPolicy.AUTO,
        validation = ValidationStatus.UNVERIFIED,
        multiInstance = true,
        backgroundAllowed = false,
        packageName = null,
        categories = emptyList(),
        noDisplay = false,
        hidden = false,
        tryExec = null,
    )
}
