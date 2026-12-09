package com.example.teleprompter_xw

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * 应用内语言设置：跟随系统 / 中文 / English。
 * API 33+ 走系统「每应用语言」（LocaleManager，改动即时生效并同步到系统设置）；
 * 低版本用本地偏好持久化 + createConfigurationContext 包装 Activity/Service 上下文。
 */
object AppLanguage {
    private const val PREFS = "app_settings"
    private const val KEY = "app_language"

    /** 当前生效的语言选择："system" / "zh" / "en" */
    fun resolve(context: Context): String =
        if (Build.VERSION.SDK_INT >= 33) {
            val tags = context.getSystemService(LocaleManager::class.java)
                ?.applicationLocales?.toLanguageTags().orEmpty()
            when (tags) {
                "zh-CN" -> "zh"
                "en-US" -> "en"
                else -> "system"
            }
        } else {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY, "system") ?: "system"
        }

    /** attachBaseContext 里包装上下文语言（"system" 时原样返回） */
    fun wrap(base: Context): Context {
        val sel = resolve(base)
        if (sel == "system") return base
        val locale = Locale.forLanguageTag(if (sel == "zh") "zh-CN" else "en-US")
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    /** 应用新语言：API 33+ 由系统自动重建界面；低版本写偏好后手动 recreate */
    fun set(activity: Activity, selection: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            val lm = activity.getSystemService(LocaleManager::class.java)
            val locales = when (selection) {
                "zh" -> LocaleList(Locale.SIMPLIFIED_CHINESE)
                "en" -> LocaleList(Locale.US)
                else -> LocaleList.getEmptyLocaleList()
            }
            lm?.applicationLocales = locales
        } else {
            activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, selection).apply()
            activity.recreate()
        }
    }
}
