local mp = require("mp")
local utils = require("mp.utils")

local run_id = os.getenv("SPATIAL_VIDEO_RUN_ID") or "missing-run-id"
local warmup_seconds = tonumber(os.getenv("SPATIAL_VIDEO_WARMUP_SECONDS") or "0") or 0
local sample_index = 0
local max_frame_drop = 0
local max_decoder_drop = 0
local max_abs_avsync = 0.0
local last_sample = nil

local function property(name, default)
    local value = mp.get_property_native(name, default)
    if value == nil then
        return default
    end
    return value
end

local function number_property(name, default)
    local value = tonumber(property(name, default))
    if value == nil then
        return default
    end
    return value
end

local function emit(kind, extra)
    sample_index = sample_index + 1
    local frame_drop = number_property("frame-drop-count", 0)
    local decoder_drop = number_property("decoder-frame-drop-count", 0)
    local avsync = number_property("avsync", 0.0)
    max_frame_drop = math.max(max_frame_drop, frame_drop)
    max_decoder_drop = math.max(max_decoder_drop, decoder_drop)
    max_abs_avsync = math.max(max_abs_avsync, math.abs(avsync))

    local record = {
        schema = 1,
        run_id = run_id,
        kind = kind,
        sample = sample_index,
        monotonic_seconds = mp.get_time(),
        time_pos = number_property("time-pos", 0.0),
        duration = number_property("duration", 0.0),
        container_fps = number_property("container-fps", 0.0),
        estimated_vf_fps = number_property("estimated-vf-fps", 0.0),
        frame_drop_count = frame_drop,
        decoder_frame_drop_count = decoder_drop,
        mistimed_frame_count = number_property("mistimed-frame-count", 0),
        vo_delayed_frame_count = number_property("vo-delayed-frame-count", 0),
        avsync = avsync,
        total_avsync_change = number_property("total-avsync-change", 0.0),
        max_frame_drop_count = max_frame_drop,
        max_decoder_frame_drop_count = max_decoder_drop,
        max_abs_avsync = max_abs_avsync,
        video_codec = property("video-codec", "unavailable"),
        video_format = property("video-format", "unavailable"),
        audio_codec = property("audio-codec-name", "unavailable"),
        hwdec = property("hwdec-current", "no"),
        current_vo = property("current-vo", "unavailable"),
        video_params = property("video-params", {}),
    }
    if last_sample ~= nil then
        if record.time_pos == 0.0 then record.time_pos = last_sample.time_pos end
        if record.duration == 0.0 then record.duration = last_sample.duration end
        if record.container_fps == 0.0 then record.container_fps = last_sample.container_fps end
        if record.video_codec == "unavailable" then record.video_codec = last_sample.video_codec end
        if record.video_format == "unavailable" then record.video_format = last_sample.video_format end
        if record.audio_codec == "unavailable" then record.audio_codec = last_sample.audio_codec end
        if record.current_vo == "unavailable" then record.current_vo = last_sample.current_vo end
        if next(record.video_params) == nil then record.video_params = last_sample.video_params end
    end
    if extra ~= nil then
        for key, value in pairs(extra) do
            record[key] = value
        end
    end
    last_sample = record
    io.stdout:write("SPATIAL_VIDEO_METRIC " .. utils.format_json(record) .. "\n")
    io.stdout:flush()
end

mp.register_event("file-loaded", function()
    if warmup_seconds > 0 then
        mp.set_property_native("pause", true)
        mp.add_timeout(warmup_seconds, function()
            mp.set_property_native("pause", false)
        end)
    end
    emit("file_loaded")
end)

mp.register_event("end-file", function(event)
    emit("end_file", {
        reason = event.reason or "unknown",
        error = event.error or "",
    })
end)

mp.register_event("shutdown", function()
    if last_sample == nil or last_sample.kind ~= "end_file" then
        emit("shutdown")
    end
end)

mp.add_periodic_timer(1.0, function()
    if property("idle-active", true) == false then
        emit("sample")
    end
end)
