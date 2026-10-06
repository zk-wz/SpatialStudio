package com.zkwz.spatialstudio.pkgman

import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateProfilesTest {
    @Test fun installationIncludesRuntimePluginsBeforeEntryPolicy() {
        val profile = CandidateProfile("remote", "remote.desktop", "remote", "1-1",
            "remote-wayland-v1", "Remote", listOf("Network"), "https://example.com", "GPL",
            listOf("libvncserver", "qt6-wayland"))
        assertEquals(listOf("remote", "libvncserver", "qt6-wayland", CandidateProfiles.entryPolicyPackage),
            CandidateProfiles.installationPackages(profile))
    }

    @Test fun applicationsWithoutPluginsKeepTheirInstallTargets() {
        val profile = CandidateProfiles.all.single { it.appId == "imv" }
        assertEquals(listOf("imv", CandidateProfiles.entryPolicyPackage),
            CandidateProfiles.installationPackages(profile))
    }
}
