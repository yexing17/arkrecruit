"use strict";
/**
 * JVM/Kotlin 文本语义的共享小工具。
 *
 * 移植时最容易踩的两个坑：
 *   ① Kotlin 清洗正则的字符类是 [\s + 字面 U+00A0]：JVM 的 \s 只匹配
 *      ASCII 空白，NBSP 是源码里单独写进去的；JS 的 \s 还会匹配
 *      U+3000/U+2007 等，所以既不能直接用 /\s/，也不能漏掉 NBSP。
 *   ② Kotlin String.isBlank()/Char.isWhitespace() 的空白集合与
 *      JS trim() 不同：包含 U+001C–U+001F、U+3000 等，不含 U+FEFF。
 *
 * solver / corrector / repository 共用这里的实现，避免三份拷贝漂移。
 */
Object.defineProperty(exports, "__esModule", { value: true });
exports.KOTLIN_CLEAN_WHITESPACE = void 0;
exports.isKotlinWhitespaceCodeUnit = isKotlinWhitespaceCodeUnit;
exports.isKotlinBlank = isKotlinBlank;
/** Kotlin Regex("[\\s\u00A0]") 的等价字符类：ASCII 空白 + 字面 NBSP */
exports.KOTLIN_CLEAN_WHITESPACE = /[ \t\n\u000B\f\r\u00A0]/g;
/** Java Character.isWhitespace(ch) || Character.isSpaceChar(ch)，即 Kotlin Char.isWhitespace() */
function isKotlinWhitespaceCodeUnit(c) {
    return ((c >= 0x0009 && c <= 0x000d) ||
        (c >= 0x001c && c <= 0x0020) ||
        c === 0x00a0 ||
        c === 0x1680 ||
        (c >= 0x2000 && c <= 0x200a) ||
        c === 0x2028 ||
        c === 0x2029 ||
        c === 0x202f ||
        c === 0x205f ||
        c === 0x3000);
}
/** Kotlin String.isBlank()：所有 Char 都是空白（含 U+3000、U+00A0，不含 U+FEFF） */
function isKotlinBlank(s) {
    for (let i = 0; i < s.length; i++) {
        if (!isKotlinWhitespaceCodeUnit(s.charCodeAt(i)))
            return false;
    }
    return true;
}
