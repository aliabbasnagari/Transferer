package com.alinagari.transfrer_android

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.card.MaterialCardView

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        applyInsets(findViewById(R.id.main))

        findViewById<MaterialCardView>(R.id.cardSend).setOnClickListener {
            startActivity(Intent(this, SendActivity::class.java))
        }
        findViewById<MaterialCardView>(R.id.cardReceive).setOnClickListener {
            startActivity(Intent(this, ReceiveActivity::class.java))
        }
    }

    private fun applyInsets(root: android.view.View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
    }
}