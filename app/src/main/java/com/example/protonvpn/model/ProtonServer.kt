package com.example.protonvpn.model

import org.json.JSONObject

/**
 * One Proton VPN logical server (free tier = Tier 0).
 * Data comes from the live Proton API (api.protonvpn.ch/vpn/logicals) —
 * nothing here is hardcoded; the old file's 5 fixed IPs are gone.
 */
data class ProtonServer(
    val id: String,
    val name: String,
    val countryCode: String,
    val city: String,
    val load: Int,
    val ip: String,
    val domain: String,
    val tier: Int,
    /** The server's WireGuard public key from the logicals list ("" if Proton did not send one). */
    val wgPublicKey: String = "",
    val pingMs: Long? = null
) {
    val countryName: String get() = countryNameFa(countryCode)
    val isFree: Boolean get() = tier == 0

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("countryCode", countryCode)
        put("city", city)
        put("load", load)
        put("ip", ip)
        put("domain", domain)
        put("tier", tier)
        put("wgPublicKey", wgPublicKey)
        put("pingMs", pingMs ?: -1L)
    }

    companion object {
        fun fromJson(o: JSONObject): ProtonServer = ProtonServer(
            id = o.optString("id"),
            name = o.optString("name"),
            countryCode = o.optString("countryCode"),
            city = o.optString("city"),
            load = o.optInt("load", 0),
            ip = o.optString("ip"),
            domain = o.optString("domain"),
            tier = o.optInt("tier", 0),
            wgPublicKey = o.optString("wgPublicKey"),
            pingMs = o.optLong("pingMs", -1L).takeIf { it >= 0 }
        )
    }
}

/** Persian country names for the codes Proton returns. Unknown codes fall back to the code itself. */
fun countryNameFa(code: String): String = when (code.uppercase()) {
    "US" -> "آمریکا"
    "NL" -> "هلند"
    "JP" -> "ژاپن"
    "DE" -> "آلمان"
    "RO" -> "رومانی"
    "CH" -> "سوئیس"
    "FR" -> "فرانسه"
    "GB" -> "بریتانیا"
    "CA" -> "کانادا"
    "AU" -> "استرالیا"
    "SE" -> "سوئد"
    "NO" -> "نروژ"
    "PL" -> "لهستان"
    "ES" -> "اسپانیا"
    "IT" -> "ایتالیا"
    "BR" -> "برزیل"
    "SG" -> "سنگاپور"
    "KR" -> "کره جنوبی"
    "IN" -> "هند"
    "MX" -> "مکزیک"
    "AR" -> "آرژانتین"
    "AT" -> "اتریش"
    "BE" -> "بلژیک"
    "CZ" -> "چک"
    "DK" -> "دانمارک"
    "FI" -> "فنلاند"
    "GR" -> "یونان"
    "HU" -> "مجارستان"
    "IE" -> "ایرلند"
    "IL" -> "اسرائیل"
    "IS" -> "ایسلند"
    "LU" -> "لوکزامبورگ"
    "NZ" -> "نیوزیلند"
    "PT" -> "پرتغال"
    "SK" -> "اسلواکی"
    "SI" -> "اسلوونی"
    "ZA" -> "آفریقای جنوبی"
    "TR" -> "ترکیه"
    "UA" -> "اوکراین"
    "AE" -> "امارات"
    "CL" -> "شیلی"
    "CO" -> "کلمبیا"
    "HR" -> "کرواسی"
    "EE" -> "استونی"
    "LV" -> "لتونی"
    "LT" -> "لیتوانی"
    "MY" -> "مالزی"
    "ID" -> "اندونزی"
    "TH" -> "تایلند"
    "TW" -> "تایوان"
    "HK" -> "هنگ‌کنگ"
    "PH" -> "فیلیپین"
    "VN" -> "ویتنام"
    else -> code.uppercase()
}
