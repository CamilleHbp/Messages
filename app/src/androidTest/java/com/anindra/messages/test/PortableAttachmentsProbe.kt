package com.anindra.messages.test

import android.app.Instrumentation
import android.os.Bundle

class PortableAttachmentsProbe : Instrumentation() {
    private lateinit var marker: String

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        marker = requireNotNull(arguments.getString("marker"))
        start()
    }

    override fun onStart() {
        runOnMainSync {}
        PortablePhotosProbe(marker).run(this)
    }
}
