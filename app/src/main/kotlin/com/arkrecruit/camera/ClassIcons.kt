package com.arkrecruit.camera

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * 职业标志仓库：assets/classes/ 下 8 个 PRTS 职业标志（白线透明底无损 WebP，共 7KB）。
 * 素材版权属鹰角网络（assets/classes/NOTICE.txt），经 PRTS.wiki 分发，
 * 非商业 fan 工具用途。缺失时 UI 回退为职业首字。
 */
object ClassIcons {

    /** 职业中文名 → 资源文件名（与 tools/fetch_class_icons.py 一一对应） */
    private val files = mapOf(
        "先锋" to "vanguard.webp",
        "近卫" to "guard.webp",
        "狙击" to "sniper.webp",
        "重装" to "defender.webp",
        "医疗" to "medic.webp",
        "辅助" to "supporter.webp",
        "术师" to "caster.webp",
        "特种" to "specialist.webp",
    )

    private val cache = HashMap<String, ImageBitmap?>()

    /** 解码（或命中缓存）指定职业标志；无素材/解码失败返回 null */
    @Synchronized
    fun bitmap(context: Context, cls: String?): ImageBitmap? {
        if (cls == null) return null
        if (cache.containsKey(cls)) return cache[cls]
        val file = files[cls]
        val bmp: ImageBitmap? = if (file == null) {
            null
        } else {
            try {
                context.assets.open("classes/$file").use { input ->
                    BitmapFactory.decodeStream(input)?.asImageBitmap()
                }
            } catch (t: Throwable) {
                null
            }
        }
        cache[cls] = bmp
        return bmp
    }
}
