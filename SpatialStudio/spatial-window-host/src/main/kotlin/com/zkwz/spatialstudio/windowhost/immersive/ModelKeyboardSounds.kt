package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import kotlin.random.Random

internal enum class ModelKeyboardSound { DEFAULT, DELETE, SPACE }

/** Original PicoIME samples with reduced playback gain; one pool belongs to one keyboard owner. */
internal class ModelKeyboardSounds(context: Context) {
    private val pool=SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
        AudioAttributes.Builder().setLegacyStreamType(AudioManager.STREAM_MUSIC).build()).build()
    private val normal=intArrayOf(pool.load(context,R.raw.pico_keyboard_default1,1),pool.load(context,R.raw.pico_keyboard_default2,1))
    private val delete=pool.load(context,R.raw.pico_keyboard_delete,1)
    private val space=pool.load(context,R.raw.pico_keyboard_space,1)
    fun play(sound: ModelKeyboardSound) {
        val sample=when(sound) {ModelKeyboardSound.DEFAULT -> normal[Random.nextInt(2)];ModelKeyboardSound.DELETE -> delete;ModelKeyboardSound.SPACE -> space}
        val gain=(if(sound==ModelKeyboardSound.DEFAULT).5f else 1f)*.8f
        pool.play(sample,gain,gain,1,0,1f)
    }
    fun close() {pool.release()}
}
