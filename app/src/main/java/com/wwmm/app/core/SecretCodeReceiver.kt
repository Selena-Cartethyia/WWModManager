package com.wwmm.app.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wwmm.app.MainActivity

/**
 * 拨号盘暗码唤回（*#*#9966#*#*）。
 *
 * 桌面图标隐藏后（pm disable LauncherAlias），在系统拨号盘输入
 * *#*#9966#*#*，Android 会发出 action=android.provider.Telephony.SECRET_CODE
 * 的广播（见 AndroidManifest 的 receiver 注册），这里收到后启动 MainActivity。
 * 也可从 LSPosed 管理器点进模块设置打开本应用。
 */
class SecretCodeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        try {
            AppLog.i("SecretCode", "收到暗码广播: ${intent.action}")
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (t: Throwable) {
            AppLog.e("SecretCode", "启动 MainActivity 失败: ${t.message}")
        }
    }
}
