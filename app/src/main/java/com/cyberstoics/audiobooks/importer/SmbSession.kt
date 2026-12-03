package com.cyberstoics.audiobooks.importer

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import java.io.Closeable
import java.io.InputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit

data class SmbEntry(val name: String, val path: String, val isDirectory: Boolean, val size: Long)

/**
 * A connection to one SMB share. smbj speaks SMB 2 and 3 only; SMB 1 is never used.
 * Message signing is always required, and SMB 3 encryption is required unless the
 * server entry turns it off.
 */
class SmbSession private constructor(
    private val client: SMBClient,
    private val connection: Connection,
    private val session: Session,
    private val share: DiskShare,
) : Closeable {

    fun list(path: String): List<SmbEntry> =
        share.list(path.toSmb())
            .filter { it.fileName != "." && it.fileName != ".." && !it.fileName.startsWith(".") }
            .map { info ->
                val isDir = EnumWithValue.EnumUtils.isSet(info.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY)
                SmbEntry(
                    name = info.fileName,
                    path = join(path, info.fileName),
                    isDirectory = isDir,
                    size = info.endOfFile,
                )
            }

    /** Lists every file under [path], recursively, as paths relative to [path]. */
    fun walk(path: String, maxDepth: Int = 4): List<Pair<String, SmbEntry>> {
        val out = ArrayList<Pair<String, SmbEntry>>()
        fun recurse(dir: String, prefix: String, depth: Int) {
            for (e in list(dir)) {
                if (e.isDirectory) {
                    if (depth < maxDepth) recurse(e.path, "$prefix${e.name}/", depth + 1)
                } else {
                    out += "$prefix${e.name}" to e
                }
            }
        }
        recurse(path, "", 0)
        return out
    }

    fun open(path: String): InputStream {
        val file = share.openFile(
            path.toSmb(),
            EnumSet.of(AccessMask.GENERIC_READ),
            EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ),
            SMB2CreateDisposition.FILE_OPEN,
            EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
        )
        val stream = file.inputStream
        return object : InputStream() {
            override fun read(): Int = stream.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = stream.read(b, off, len)
            override fun close() {
                runCatching { stream.close() }
                runCatching { file.close() }
            }
        }
    }

    override fun close() {
        runCatching { share.close() }
        runCatching { session.close() }
        runCatching { connection.close() }
        runCatching { client.close() }
    }

    companion object {
        fun open(server: SmbServer, password: String): SmbSession {
            val config = SmbConfig.builder()
                .withSecurityProvider(BCSecurityProvider())
                .withSigningRequired(true)
                .withEncryptData(server.requireEncryption)
                .withDfsEnabled(false)
                .withTimeout(30, TimeUnit.SECONDS)
                .withSoTimeout(60, TimeUnit.SECONDS)
                .build()
            val client = SMBClient(config)
            var connection: Connection? = null
            try {
                connection = client.connect(server.host.trim())
                val auth = if (server.isGuest) {
                    AuthenticationContext.guest()
                } else {
                    AuthenticationContext(server.username.trim(), password.toCharArray(), server.domain.trim().ifEmpty { null })
                }
                val session = connection.authenticate(auth)
                val share = session.connectShare(server.share.trim().trim('/', '\\')) as? DiskShare
                    ?: throw IllegalArgumentException("${server.share} is not a disk share")
                return SmbSession(client, connection, session, share)
            } catch (e: Exception) {
                runCatching { connection?.close() }
                runCatching { client.close() }
                throw e
            }
        }

        fun join(parent: String, name: String): String =
            if (parent.isEmpty()) name else "${parent.trimEnd('/')}/$name"

        private fun String.toSmb(): String = trim('/').replace('/', '\\')
    }
}
