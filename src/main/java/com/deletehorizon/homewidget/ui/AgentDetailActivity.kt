package com.deletehorizon.homewidget.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.pure.FetchStatus
import com.deletehorizon.homewidget.pure.Format
import com.deletehorizon.homewidget.pure.UsageStatus
import com.deletehorizon.homewidget.widget.WidgetRenderer

class AgentDetailActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_agent_detail)
        applyEdgeToEdgeInsets(findViewById(R.id.agent_detail_root))

        val text = findViewById<TextView>(R.id.text_agent_detail)
        val model = WidgetRenderer.buildModel(this)
        val agents = model.dashboard?.agents
        val lines = mutableListOf<String>()
        lines += Format.agentsHeader(agents?.reportedAt, model.now)
        lines += ""
        if (agents == null) {
            lines += if (model.status == FetchStatus.UNAUTHORIZED) "토큰 확인 필요" else "에이전트 정보 없음"
        } else {
            if (agents.bots.isEmpty()) lines += "봇 정보 없음"
            for (bot in agents.bots) lines += Format.botLine(bot)
            if (agents.bots.isNotEmpty() && agents.usage.isNotEmpty()) lines += ""
            for (usage in agents.usage) {
                if (usage.status == UsageStatus.UNAVAILABLE || usage.windows.isEmpty()) {
                    lines += "${Format.providerLabel(usage.provider)} 확인 불가"
                } else {
                    for (w in usage.windows) lines += Format.usageLine(usage, w, model.now)
                }
            }
        }
        text.text = lines.joinToString("\n")

        findViewById<Button>(R.id.button_open_settings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }
}
