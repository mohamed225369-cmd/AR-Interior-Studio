package com.interior.studio.update

import java.net.URI
import java.util.Locale

internal object UpdatePolicy {
    const val REPOSITORY = "mohamed225369-cmd/AR-Interior-Studio"
    const val RELEASES = "https://github.com/$REPOSITORY/releases"
    const val LATEST_API = "https://api.github.com/repos/$REPOSITORY/releases/latest"
    const val APK_NAME = "AR-Interior-Studio.apk"
    const val MANIFEST_NAME = "update.json"
    const val MAX_APK_BYTES = 100L * 1024 * 1024
    private val tagPattern = Regex("v[0-9]+\\.[0-9]+\\.[0-9]+")
    private val hashPattern = Regex("[0-9a-f]{64}")
    private val assetHosts = setOf("github.com","release-assets.githubusercontent.com","objects.githubusercontent.com","github-releases.githubusercontent.com")

    fun validTag(tag:String):Boolean = tag.length <= 40 && tagPattern.matches(tag)
    fun validHash(hash:String):Boolean = hashPattern.matches(hash)
    fun assetUrl(tag:String,name:String):String {
        require(validTag(tag) && name in setOf(APK_NAME,MANIFEST_NAME))
        return "$RELEASES/download/$tag/$name"
    }
    fun allowedUrl(value:String,api:Boolean):Boolean = try {
        val uri=URI(value)
        val host=uri.host?.lowercase(Locale.ROOT)
        uri.scheme.equals("https",true) && uri.userInfo==null && uri.fragment==null &&
            (uri.port==-1 || uri.port==443) &&
            (if(api) value==LATEST_API else host in assetHosts)
    } catch(_:Exception) { false }

    fun validMetadata(tag:String, versionName:String, versionCode:Long, apkBytes:Long,
                      checksum:String, signer:String):Boolean =
        validTag(tag) && tag=="v$versionName" && versionCode in 1..2100000000L &&
            apkBytes in 1..MAX_APK_BYTES && validHash(checksum) && validHash(signer)

    fun checkInterval(retrySoon:Boolean):Long = if(retrySoon) 60L*1000 else 6L*60*60*1000

    fun downloadPercent(downloaded:Long,expected:Long):Int {
        require(expected in 1..MAX_APK_BYTES)
        return (downloaded.coerceIn(0,expected)*100/expected).toInt()
    }

    fun formatBytes(bytes:Long):String = String.format(Locale.ROOT,"%.2f MB",bytes/1000000.0)

    enum class Decision { CURRENT, AVAILABLE, DIFFERENT_SIGNER, OLDER }
    fun decide(installedCode:Long,releaseCode:Long,installedSigner:String,releaseSigner:String):Decision {
        if(releaseCode<installedCode) return Decision.OLDER
        if(installedSigner!=releaseSigner) return Decision.DIFFERENT_SIGNER
        return if(releaseCode>installedCode) Decision.AVAILABLE else Decision.CURRENT
    }
}
