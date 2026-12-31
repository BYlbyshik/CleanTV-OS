package org.cleantv.installer

import android.content.Context

/** One serialized session per UI. No automatic discovery, background jobs or remote control. */
internal class InstallClient(context: Context) {
    private val source = GithubApk(context.applicationContext)
    private val link = TvAdb(context.applicationContext)
    private var verified: ReleaseApk? = null
    private var inspected: Triple<String, Int, Target>? = null

    @Synchronized fun clearDownload() {
        verified?.file?.delete()
        verified = null
    }

    @Synchronized fun download(progress: (Int) -> Unit): ReleaseApk {
        clearDownload()
        return source.download(progress).also { verified = it }
    }

    @Synchronized fun pair(ip: String, port: Int, code: ByteArray) {
        try {
            inspected = null
            validateEndpoint(ip, port)
            if (code.size != 6 || code.any { it.toInt() !in 48..57 })
                throw InstallerFailure("Нужны шесть цифр с телевизора.", "Enter six digits shown on the TV.")
            link.pair(ip, port, code)
        } finally {
            code.fill(0)
        }
    }

    @Synchronized fun inspect(ip: String, port: Int): Target {
        inspected = null
        validateEndpoint(ip, port)
        return link.inspect(ip, port).also { inspected = Triple(ip, port, it) }
    }

    @Synchronized fun install(ip: String, port: Int, apk: ReleaseApk, progress: (Int) -> Unit): Target {
        validateEndpoint(ip, port)
        val session = inspected
        if (session == null || session.first != ip || session.second != port || apk != verified)
            throw InstallerFailure("Проверьте выпуск и телевизор ещё раз.", "Check the release and the TV again.")
        inspected = null
        validateUpdate(session.third, apk)
        source.recheck(apk)
        return link.install(ip, port, apk, session.third, progress).also {
            if (it.versionCode != apk.versionCode)
                throw InstallerFailure("Телевизор не подтвердил новую версию.", "The TV did not confirm the update.")
            inspected = Triple(ip, port, it)
        }
    }
}
