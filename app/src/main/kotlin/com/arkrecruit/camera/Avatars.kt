package com.arkrecruit.camera

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONObject

/**
 * 干员头像仓库：assets/avatars.json 名称映射 + assets/avatars/ 下的 .webp 文件 按需解码。
 *
 * 素材版权属鹰角网络（assets/avatars/NOTICE.txt），经 PRTS.wiki 分发，
 * 非商业 fan 工具用途。缺失头像的干员返回 null，UI 回退为色块卡片。
 *
 * 解码成本：128px WebP 每张 <1ms 级，但同一干员在多个组合里重复出现，
 * 用进程级缓存避免重复解码；156 张全缓存也只占 ~9MB 内存，
 * 不设 LRU 上限 —— 解码过的全是用户正在看的。
 */
object Avatars {

    @Volatile
    private var map: Map<String, String> = emptyMap()

    private val cache = HashMap<String, ImageBitmap?>()

    @Volatile
    private var loaded = false

    /** 应用启动时调一次（幂等）；失败静默 —— 无头像时全部回退色块卡片 */
    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        try {
            val text = context.assets.open("avatars.json").bufferedReader().use { it.readText() }
            val obj = JSONObject(text).getJSONObject("map")
            val m = HashMap<String, String>()
            for (key in obj.keys()) m[key] = obj.getString(key)
            map = m
        } catch (t: Throwable) {
            map = emptyMap()
        }
    }

    fun has(name: String): Boolean = map.containsKey(name)

    /** 解码（或命中缓存）指定干员头像；无素材/解码失败返回 null */
    @Synchronized
    fun bitmap(context: Context, name: String): ImageBitmap? {
        if (cache.containsKey(name)) return cache[name]
        val file = map[name]
        val bmp: ImageBitmap? = if (file == null) {
            null
        } else {
            try {
                context.assets.open("avatars/$file").use { input ->
                    BitmapFactory.decodeStream(input)?.asImageBitmap()
                }
            } catch (t: Throwable) {
                null
            }
        }
        cache[name] = bmp
        return bmp
    }
}
