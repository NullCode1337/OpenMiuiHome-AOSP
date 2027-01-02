package com.miui.home.launcher.osmosis

import android.app.Service
import android.content.Intent
import android.os.ParcelFileDescriptor
import com.miui.home.home
import io.grpc.Metadata
import io.grpc.MethodDescriptor
import io.grpc.Server
import io.grpc.ServerCall
import io.grpc.ServerServiceDefinition
import io.grpc.Status
import io.grpc.binder.AndroidComponentAddress
import io.grpc.binder.BinderServerBuilder
import io.grpc.binder.IBinderReceiver
import io.grpc.binder.InboundParcelablePolicy
import io.grpc.binder.ParcelableUtils
import io.grpc.binder.SecurityPolicies
import io.grpc.binder.ServerSecurityPolicy
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class OsmosisSourceService : OsmosisService(source = true)
class OsmosisTargetService : OsmosisService(source = false)

abstract class OsmosisService(private val source: Boolean) : Service() {
    private val receiver = IBinderReceiver()
    private data class Pending(val transfer: LayoutTransfer.Transfer, val time: Long)
    private val pending = ConcurrentHashMap<String, Pending>()
    private lateinit var server: Server

    override fun onCreate() {
        super.onCreate()
        val role = if (source) "SourceService" else "TargetService"
        val serviceName = "com.google.android.libraries.restore.osmigration.systemappapi.$role"
        val methods = if (source) listOf("Handshake", "Index", "ExportItem", "ExportItemsDone")
            else listOf("Handshake", "ImportItem", "ImportItemsDone")
        val api = ServerServiceDefinition.builder(serviceName)
        for (method in methods) {
            val descriptor = MethodDescriptor.newBuilder<ByteArray, ByteArray>()
                .setType(MethodDescriptor.MethodType.UNARY)
                .setFullMethodName(MethodDescriptor.generateFullMethodName(serviceName, method))
                .setRequestMarshaller(Bytes).setResponseMarshaller(Bytes).build()
            api.addMethod(descriptor) { call, headers ->
                call.request(2)
                Request(method, call, headers)
            }
        }
        val policy = SecurityPolicies.hasSignatureSha256Hash(packageManager, "com.google.android.apps.restore",
            RESTORE_CERTIFICATE.hexToByteArray())
        server = BinderServerBuilder.forAddress(AndroidComponentAddress.forContext(this), receiver)
            .securityPolicy(ServerSecurityPolicy.newBuilder().servicePolicy(serviceName, policy).build())
            .inboundParcelablePolicy(InboundParcelablePolicy.newBuilder().setAcceptParcelableMetadataValues(true).build())
            .addService(api.build()).build().start()
    }

    override fun onBind(intent: Intent) = receiver.get()

    override fun onDestroy() {
        if (::server.isInitialized) server.shutdownNow()
        pending.clear()
        super.onDestroy()
    }

    private inner class Request(
        private val method: String,
        private val call: ServerCall<ByteArray, ByteArray>,
        private val headers: Metadata,
    ) : ServerCall.Listener<ByteArray>() {
        private var request: ByteArray? = null
        private var duplicate = false
        private var exported: ParcelFileDescriptor? = null

        override fun onMessage(message: ByteArray) {
            if (request != null) duplicate = true
            request = message
        }

        override fun onHalfClose() {
            val trailers = Metadata()
            val reply = runCatching {
                require(!duplicate)
                var kind = 0
                var session = ""
                var completion = 0
                val sessionField = when (method) {
                    "Handshake" -> 2
                    "ExportItemsDone", "ImportItemsDone" -> 3
                    else -> 4
                }
                requireNotNull(request).fields { field, wire ->
                    when {
                        field == 1 && wire == 0 -> kind = readInt32()
                        field == sessionField && wire == 2 -> session = readStringRequireUtf8()
                        field == 2 && wire == 0 -> completion = readInt32()
                        else -> return@fields false
                    }
                    true
                }
                require(session.length <= 512)
                if (method == "Handshake") {
                    return@runCatching message {
                        writeBool(1, kind == HOME_LAYOUT)
                        if (!source && kind == HOME_LAYOUT) writeByteArray(4, message { writeInt32(1, 2000) })
                    }
                }
                require(kind == HOME_LAYOUT)
                when (method) {
                    "Index" -> {
                        val layout = LayoutTransfer.export(home.load().workspace)
                        message {
                            writeInt64(1, 1)
                            writeInt64(2, layout.size.toLong())
                            writeByteArray(3, byteArrayOf())
                        }
                    }
                    "ExportItem" -> {
                        val layout = LayoutTransfer.export(home.load().workspace)
                        val (read, write) = ParcelFileDescriptor.createPipe()
                        exported = read
                        trailers.put(DESCRIPTOR, read)
                        home.scope.launch(Dispatchers.IO) {
                            runCatching { ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(layout) } }
                                .onFailure { android.util.Log.d("Osmosis", "Transfer closed by receiver") }
                        }
                        message { writeByteArray(2, message { writeBool(2, true) }) }
                    }
                    "ImportItem" -> {
                        val input = requireNotNull(headers.get(DESCRIPTOR))
                        val now = android.os.SystemClock.elapsedRealtime()
                        pending.entries.removeAll { now - it.value.time > PENDING_TTL_MS }
                        val bytes = ParcelFileDescriptor.AutoCloseInputStream(input).use { it.readNBytes(MAX_LAYOUT + 1) }
                        require(bytes.size in 1..MAX_LAYOUT)
                        require(pending.size < 8 || pending.containsKey(session))
                        pending[session] = Pending(LayoutTransfer.parse(bytes), now)
                        byteArrayOf()
                    }
                    "ImportItemsDone" -> {
                        val transfer = pending.remove(session)?.transfer
                        val success = transfer != null && completion == 1
                        if (transfer != null && success) {
                            home.change { state ->
                                state.copy(workspace = LayoutTransfer.apply(transfer, state.workspace, home.catalog.value))
                            }
                        }
                        message { writeInt32(if (success) 1 else 3, 1) }
                    }
                    else -> byteArrayOf()
                }
            }.getOrElse {
                call.close(Status.INVALID_ARGUMENT.withDescription("Invalid homescreen transfer"), Metadata())
                return
            }
            if (!call.isCancelled) {
                call.sendHeaders(Metadata())
                call.sendMessage(reply)
                call.close(Status.OK, trailers)
            }
        }

        override fun onComplete() = release()
        override fun onCancel() = release()

        private fun release() {
            exported?.close()
            exported = null
        }
    }

    private object Bytes : MethodDescriptor.Marshaller<ByteArray> {
        override fun stream(value: ByteArray) = value.inputStream()
        override fun parse(stream: InputStream): ByteArray = stream.readNBytes(65537).also { require(it.size <= 65536) }
    }

    companion object {
        private const val HOME_LAYOUT = 13
        private const val MAX_LAYOUT = 4 * 1024 * 1024
        private const val PENDING_TTL_MS = 10 * 60 * 1000L
        private const val RESTORE_CERTIFICATE = "56BE132B780656FE2444CD34326EB5D7AAC91D2096ABF0FE673A99270622EC87"
        private val DESCRIPTOR = ParcelableUtils.metadataKey("pfd-keys-bin", ParcelFileDescriptor.CREATOR)
    }
}
