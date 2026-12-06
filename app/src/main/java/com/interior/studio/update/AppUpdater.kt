package com.interior.studio.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.SystemClock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

internal data class ReleaseInfo(
    val tag:String, val versionName:String, val versionCode:Long, val bytes:Long,
    val checksum:String, val signer:String
)
internal enum class UpdatePhase { IDLE, CHECKING, CURRENT, AVAILABLE, DOWNLOADING, INSTALL, MIGRATE, ERROR, NO_RELEASE }
internal data class UpdateState(
    val phase:UpdatePhase, val message:String, val release:ReleaseInfo?=null, val apk:File?=null
)

/** Network and file operations run off the UI/AR threads. No GitHub token or user data is sent. */
internal class AppUpdater(context:Context, private val callback:(UpdateState)->Unit) {
    private val app=context.applicationContext
    private val executor=Executors.newSingleThreadExecutor()
    @Volatile private var closed=false
    @Volatile var state=UpdateState(UpdatePhase.IDLE,"Check for app updates")
        private set
    private var lastCheck=-1L
    private val updateDir=File(app.cacheDir,"updates")
    private val cachedApk:File get() = File(updateDir,"update.apk")
    private class NoRelease:Exception()

    private fun publish(value:UpdateState) {
        if(!closed) { state=value; callback(value) }
    }
    fun check(force:Boolean=false) {
        if(closed || state.phase in setOf(UpdatePhase.CHECKING,UpdatePhase.DOWNLOADING)) return
        if(state.phase==UpdatePhase.INSTALL) {
            if(state.apk?.isFile!=true) recoverMissingDownload()
            return
        }
        val now=SystemClock.elapsedRealtime()
        if(!force && lastCheck>=0 && now-lastCheck<UpdatePolicy.checkInterval(state.phase==UpdatePhase.ERROR || state.phase==UpdatePhase.NO_RELEASE)) return
        lastCheck=now
        publish(UpdateState(UpdatePhase.CHECKING,"Checking GitHub Releases…"))
        executor.execute {
            try {
                val info=readRelease()
                val installed=installedPackage()
                val signer=certificate(installed)
                when(UpdatePolicy.decide(installed.longVersionCode,info.versionCode,signer,info.signer)) {
                    UpdatePolicy.Decision.AVAILABLE -> {
                        // Reuse only an exact, fully re-verified download from an earlier launch.
                        if(verifiedCache(info)) {
                            publish(UpdateState(UpdatePhase.INSTALL,"Verified update "+info.versionName+" • ready to install",info,cachedApk))
                        } else publish(UpdateState(UpdatePhase.AVAILABLE,
                            "Version "+info.versionName+" available • "+UpdatePolicy.formatBytes(info.bytes),info))
                    }
                    UpdatePolicy.Decision.DIFFERENT_SIGNER -> {
                        cachedApk.delete()
                        publish(UpdateState(UpdatePhase.MIGRATE,
                            "This build has a different signing key. Install the official signed release once.",info))
                    }
                    UpdatePolicy.Decision.CURRENT -> {
                        cachedApk.delete()
                        publish(UpdateState(UpdatePhase.CURRENT,"You're up to date • "+info.versionName))
                    }
                    UpdatePolicy.Decision.OLDER -> {
                        cachedApk.delete()
                        publish(UpdateState(UpdatePhase.CURRENT,"Installed version is newer than the published release"))
                    }
                }
            } catch(_:NoRelease) {
                publish(UpdateState(UpdatePhase.NO_RELEASE,"No signed release published yet"))
            } catch(e:Exception) {
                publish(UpdateState(UpdatePhase.ERROR,"Update check failed: "+reason(e)))
            }
        }
    }

    fun recoverMissingDownload() {
        val previous=state
        val info=previous.release ?: return
        if(closed || previous.phase!=UpdatePhase.INSTALL) return
        if(previous.apk?.isFile==true) return
        publish(UpdateState(UpdatePhase.AVAILABLE,"Downloaded file was cleared • download again",info))
    }

    private fun verifiedCache(info:ReleaseInfo):Boolean {
        val file=cachedApk
        if(!file.isFile) return false
        return try {
            require(file.length()==info.bytes)
            val digest=MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer=ByteArray(64*1024)
                var total=0L
                while(true) {
                    check(!closed && !Thread.currentThread().isInterrupted)
                    val count=input.read(buffer)
                    if(count<0) break
                    total+=count
                    require(total<=info.bytes)
                    digest.update(buffer,0,count)
                }
                require(total==info.bytes)
            }
            require(hex(digest.digest())==info.checksum)
            verifyArchive(file,info)
            true
        } catch(_:Exception) {
            if(!closed) file.delete()
            false
        }
    }

    fun download() {
        val info=state.release ?: return
        if(closed || state.phase!=UpdatePhase.AVAILABLE) return
        publish(UpdateState(UpdatePhase.DOWNLOADING,"Downloading "+info.versionName+" • 0%",info))
        executor.execute {
            val part=File(updateDir,"download-part.apk")
            val target=cachedApk
            try {
                check(updateDir.isDirectory || updateDir.mkdirs()) { "Cannot prepare download folder" }
                part.delete()
                val digest=MessageDigest.getInstance("SHA-256")
                val url=UpdatePolicy.assetUrl(info.tag,UpdatePolicy.APK_NAME)
                val connection=open(url,false,"application/octet-stream")
                try {
                    val length=connection.contentLengthLong
                    require(length<0 || length==info.bytes) { "Unexpected APK size" }
                    var total=0L; var lastPercent=0
                    connection.inputStream.use { input ->
                        part.outputStream().buffered().use { output ->
                            val buffer=ByteArray(64*1024)
                            while(true) {
                                check(!closed && !Thread.currentThread().isInterrupted) { "Download cancelled" }
                                val count=input.read(buffer)
                                if(count<0) break
                                total+=count
                                require(total<=info.bytes && total<=UpdatePolicy.MAX_APK_BYTES) { "APK exceeds declared size" }
                                digest.update(buffer,0,count); output.write(buffer,0,count)
                                val percent=UpdatePolicy.downloadPercent(total,info.bytes)
                                if(percent>=lastPercent+5 || (percent==100 && lastPercent!=100)) {
                                    lastPercent=percent
                                    publish(UpdateState(UpdatePhase.DOWNLOADING,"Downloading "+percent+"% • "+UpdatePolicy.formatBytes(total)+" / "+UpdatePolicy.formatBytes(info.bytes),info))
                                }
                            }
                        }
                    }
                    require(total==info.bytes) { "Incomplete download" }
                } finally { connection.disconnect() }
                require(hex(digest.digest())==info.checksum) { "APK checksum mismatch" }
                publish(UpdateState(UpdatePhase.DOWNLOADING,"Verifying package and signing certificate…",info))
                verifyArchive(part,info)
                if(target.exists()) check(target.delete()) { "Cannot replace old update" }
                check(part.renameTo(target)) { "Cannot save update" }
                publish(UpdateState(UpdatePhase.INSTALL,"Verified update "+info.versionName+" • ready to install",info,target))
            } catch(e:Exception) {
                part.delete()
                publish(UpdateState(UpdatePhase.AVAILABLE,"Download failed: "+reason(e)+" • tap to retry",info))
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun installedPackage():PackageInfo =
        app.packageManager.getPackageInfo(app.packageName,PackageManager.GET_SIGNING_CERTIFICATES)

    private fun certificate(info:PackageInfo):String {
        val signers=info.signingInfo?.apkContentsSigners ?: error("Missing signing certificate")
        require(signers.size==1) { "Unsupported multiple signers" }
        return hex(MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray()))
    }

    @Suppress("DEPRECATION")
    private fun verifyArchive(file:File,info:ReleaseInfo) {
        val archive=app.packageManager.getPackageArchiveInfo(file.absolutePath,PackageManager.GET_SIGNING_CERTIFICATES)
            ?: error("Invalid APK")
        require(archive.packageName==app.packageName) { "Wrong Android package" }
        require(archive.longVersionCode==info.versionCode && archive.versionName==info.versionName) { "APK version mismatch" }
        val installed=installedPackage()
        require(archive.longVersionCode>installed.longVersionCode) { "Downgrades or equal-version installs are not allowed" }
        require(certificate(archive)==info.signer && certificate(installed)==info.signer) { "Signing certificate mismatch" }
    }

    private fun readRelease():ReleaseInfo {
        val release=JSONObject(readSmall(UpdatePolicy.LATEST_API,true,512*1024))
        require(!release.optBoolean("draft") && !release.optBoolean("prerelease")) { "Not a stable release" }
        val tag=release.getString("tag_name")
        require(UpdatePolicy.validTag(tag)) { "Invalid release tag" }
        val assets=release.getJSONArray("assets")
        var apkFound=false
        var manifestFound=false
        var assetBytes=-1L
        for(i in 0 until assets.length()) {
            val asset=assets.getJSONObject(i)
            when(asset.optString("name")) {
                UpdatePolicy.APK_NAME -> {
                    require(!apkFound && asset.getString("browser_download_url")==UpdatePolicy.assetUrl(tag,UpdatePolicy.APK_NAME))
                    apkFound=true; assetBytes=asset.getLong("size")
                }
                UpdatePolicy.MANIFEST_NAME -> {
                    require(!manifestFound && asset.getString("browser_download_url")==UpdatePolicy.assetUrl(tag,UpdatePolicy.MANIFEST_NAME))
                    manifestFound=true
                }
            }
        }
        require(apkFound && manifestFound) { "Release does not contain a signed update and manifest" }
        val metadata=JSONObject(readSmall(UpdatePolicy.assetUrl(tag,UpdatePolicy.MANIFEST_NAME),false,16*1024))
        require(metadata.getInt("schema")==1 && metadata.getString("packageName")==app.packageName &&
            metadata.getString("apk")==UpdatePolicy.APK_NAME) { "Unsupported update manifest" }
        val versionName=metadata.getString("versionName")
        val versionCode=metadata.getLong("versionCode")
        val bytes=metadata.getLong("bytes")
        val checksum=metadata.getString("sha256").lowercase(Locale.ROOT)
        val signer=metadata.getString("certificateSha256").lowercase(Locale.ROOT)
        require(UpdatePolicy.validMetadata(tag,versionName,versionCode,bytes,checksum,signer) && bytes==assetBytes) { "Invalid update metadata" }
        return ReleaseInfo(tag,versionName,versionCode,bytes,checksum,signer)
    }

    private fun readSmall(url:String,api:Boolean,limit:Int):String {
        val connection=open(url,api,if(api) "application/vnd.github+json" else "application/octet-stream")
        try {
            return connection.inputStream.use { input ->
                val out=ByteArrayOutputStream(); val buffer=ByteArray(8192)
                while(true) {
                    check(!closed) { "Cancelled" }
                    val n=input.read(buffer)
                    if(n<0) break
                    require(out.size()+n<=limit) { "Update response too large" }
                    out.write(buffer,0,n)
                }
                out.toString(Charsets.UTF_8.name())
            }
        } finally { connection.disconnect() }
    }

    private fun open(start:String,api:Boolean,accept:String):HttpsURLConnection {
        var current=start
        repeat(6) {
            check(!closed) { "Cancelled" }
            require(UpdatePolicy.allowedUrl(current,api)) { "Untrusted update URL" }
            val conn=(URL(current).openConnection() as HttpsURLConnection).apply {
                instanceFollowRedirects=false; connectTimeout=15000; readTimeout=30000
                setRequestProperty("Accept",accept)
                setRequestProperty("User-Agent","AR-Interior-Studio-Updater")
                setRequestProperty("Accept-Encoding","identity")
            }
            try {
                when(val code=conn.responseCode) {
                    200 -> return conn
                    301,302,303,307,308 -> {
                        require(!api) { "Unexpected API redirect" }
                        val location=conn.getHeaderField("Location") ?: error("Invalid redirect")
                        current=URL(URL(current),location).toString()
                    }
                    404 -> if(api) throw NoRelease() else error("Release asset not found")
                    403,429 -> error("GitHub rate limit or access denied; retry later")
                    else -> error("GitHub HTTP "+code)
                }
            } catch(e:Exception) { conn.disconnect(); throw e }
            conn.disconnect()
        }
        error("Too many redirects")
    }

    fun close() { closed=true; executor.shutdownNow() }
    private fun reason(e:Exception):String = (e.message ?: e.javaClass.simpleName).take(120)
    private fun hex(bytes:ByteArray):String = bytes.joinToString("") { "%02x".format(Locale.ROOT,it.toInt() and 255) }
}
