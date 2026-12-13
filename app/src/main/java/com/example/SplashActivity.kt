package com.example

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Android 12 öncesi cihazlar için derin siyah (#0A0806) arka planlı, ortada tek altın dalga vektör ikonu
 * ve gezinme çubuğunun üzerinde en altta "from Lebleby" imzası sunan basit açılış aktivitesi.
 * Android 12+ cihazlarda ise devre dışıdır ve doğrudan Android SplashScreen API kullanılır.
 */
@SuppressLint("CustomSplashScreen")
class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // Güvenlik ağı: Android 12+ cihazlarda yanlışlıkla başlatılırsa doğrudan MainActivity'ye geç
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            super.onCreate(savedInstanceState)
            launchMainAndFinish(animate = false)
            return
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0A0806")),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0A0806"))
        )
        super.onCreate(savedInstanceState)

        setContent {
            LaunchedEffect(Unit) {
                delay(750L)
                launchMainAndFinish(animate = true)
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0806))
                    .testTag("legacy_splash_screen")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(164.dp)
                        .align(Alignment.Center)
                        .testTag("legacy_splash_icon")
                )

                Text(
                    text = stringResource(R.string.splash_from_lebleby),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 1.6.sp
                    ),
                    color = Color(0xFFD4A857).copy(alpha = 0.88f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(bottom = 32.dp)
                        .testTag("splash_from_lebleby_text")
                )
            }
        }
    }

    private fun launchMainAndFinish(animate: Boolean) {
        val intent = Intent(this, MainActivity::class.java).apply {
            if (getIntent()?.action != null && getIntent()?.action != Intent.ACTION_MAIN) {
                action = getIntent()?.action
                getIntent()?.extras?.let { putExtras(it) }
            }
        }
        startActivity(intent)
        if (animate) {
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        finish()
    }
}
