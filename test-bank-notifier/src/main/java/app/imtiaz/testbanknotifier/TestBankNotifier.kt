package app.imtiaz.testbanknotifier

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicInteger

object SyntheticNotifier {
    const val CHANNEL_ID = "synthetic_bank_alerts"
    private val nextId = AtomicInteger(1000)

    fun post(context: Context, title: String, text: String, id: Int = nextId.incrementAndGet()) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Synthetic Bank Notifications",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            manager.createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        manager.notify(id, notification)
    }
}

class PostBankNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: "LHV Bank"
        val text = intent.getStringExtra("text") ?: "Card payment of EUR 12.50 at Rimi"
        val id = intent.getIntExtra("id", (System.currentTimeMillis() % 100000).toInt())
        SyntheticNotifier.post(context, title, text, id)
    }
}

class TestBankActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }
        layout.addView(TextView(this).apply {
            text = "Synthetic Bank Notifier (QA Tool)"
            textSize = 20f
        })
        val samples = listOf(
            "LHV Expense (EN)" to ("LHV" to "Card payment of EUR 12.50 at Rimi"),
            "Swedbank Expense (ET)" to ("Swedbank" to "Kaardimakse 8,45 EUR SELVER"),
            "SEB Income (ET)" to ("SEB" to "Kontole laekus 250,00 EUR Employer OU"),
            "Revolut Spend" to ("Revolut" to "€4.90 spent at Bolt"),
            "OTP (Must Ignore)" to ("LHV Security" to "Your one-time verification code is 492817. Do not share.")
        )
        samples.forEach { (label, pair) ->
            layout.addView(Button(this).apply {
                text = label
                setOnClickListener {
                    SyntheticNotifier.post(this@TestBankActivity, pair.first, pair.second)
                }
            })
        }
        setContentView(layout)
    }
}
