package com.lexiaa.music

import android.app.Application

class LexiaaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        MusicRepository.init()
    }
}
