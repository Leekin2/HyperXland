package io.github.leekin2.xhyperisland.core.data

object PopularApps {
    val PACKAGES: List<String> = listOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram",
        "com.instagram.android",
        "com.facebook.orca",
        "com.facebook.katana",
        "org.thoughtcrime.securesms",
        "com.discord",
        "com.snapchat.android",
        "com.viber.voip",
        "com.turkcell.bip",
        "jp.naver.line.android",
        "com.kakao.talk",
        "com.tencent.mm",
        "com.tencent.mobileqq",
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.google.android.dialer",
        "com.google.android.gm",
        "com.microsoft.office.outlook",
        "com.microsoft.teams",
        "com.Slack",
        "com.twitter.android",
        "com.android.vending",
        "com.android.providers.downloads",
        "com.google.android.apps.maps",
        "com.waze",
        "com.ubercab",
        "com.google.android.calendar",
    )

    fun installed(installedPackages: Collection<String>): List<String> {
        if (installedPackages.isEmpty()) return emptyList()
        val installedSet = if (installedPackages is Set<String>) {
            installedPackages
        } else {
            installedPackages.toHashSet()
        }
        return PACKAGES.filter { it in installedSet }
    }
}
