package com.zkwz.spatialstudio.runtime.api

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The code table must stay in sync with protocol/control-schema/v1.md.
 * Any change here requires bumping IpcVersion and updating that document.
 */
class ErrorCodesTest {

    @Test
    fun tableMatchesProtocolDocument() {
        assertEquals(0, ErrorCode.OK.code)
        // window-host
        assertEquals(1001, ErrorCode.CONTAINER_NOT_REGISTERED.code)
        assertEquals(1002, ErrorCode.CONTAINER_OPEN_FAILED.code)
        assertEquals(1003, ErrorCode.CONTAINER_CLOSE_FAILED.code)
        assertEquals(1004, ErrorCode.SURFACE_INVALID.code)
        assertEquals(1005, ErrorCode.DENSITY_MISMATCH.code)
        // diagnostics
        assertEquals(2001, ErrorCode.LOG_WRITE_FAILED.code)
        assertEquals(2002, ErrorCode.LOG_OVERFLOW_DROPPED.code)
        assertEquals(2003, ErrorCode.EXPORT_FAILED.code)
        // native bridge
        assertEquals(3001, ErrorCode.NATIVE_LOAD_FAILED.code)
        // rootfs manager + runtime supervisor
        assertEquals(4001, ErrorCode.ROOTFS_ABSENT.code)
        assertEquals(4006, ErrorCode.SESSION_START_FAILED.code)
        assertEquals(4009, ErrorCode.GUEST_INIT_PROTOCOL_ERROR.code)
        assertEquals(4010, ErrorCode.SUPERVISOR_STALE_STATE_RECOVERED.code)
        assertEquals(4011, ErrorCode.GUEST_INIT_VERSION_MISMATCH.code)
        assertEquals(4012, ErrorCode.ROOTFS_INSTALL_IN_PROGRESS.code)
        assertEquals(6003, ErrorCode.GPU_PROBE_FAILED.code)
        assertEquals(7001, ErrorCode.PKG_PROTOCOL_ERROR.code)
        assertEquals(7008, ErrorCode.PKG_CANCELLED.code)
        assertEquals(7102, ErrorCode.CATALOG_EXEC_REJECTED.code)
        assertEquals(7201, ErrorCode.IME_UNAVAILABLE.code)
        assertEquals(7301, ErrorCode.AUDIO_START_FAILED.code)
        // unknown
        assertEquals(9999, ErrorCode.UNKNOWN.code)
    }

    @Test
    fun ipcVersionIsSix() {
        assertEquals(6, IpcVersion.CURRENT)
    }
}
