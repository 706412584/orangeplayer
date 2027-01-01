package com.orange.player.compose

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.lang.reflect.Proxy
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.*

/** 复用宿主已有的可选 DLNA 库，仅替换选择和控制界面。 */
internal class CitrusCastSession(private val player: CitrusPlayer) {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var scanJob: Job? = null
    private var scanGeneration = 0
    private var transport: Any? = null
    private var query: Any? = null
    private var active = true
    internal val devices = mutableStateListOf<Any>()
    internal var status by mutableStateOf("请让手机与电视连接同一局域网")
    internal var selected by mutableStateOf("")
    internal var position by mutableIntStateOf(0)
    internal var duration by mutableIntStateOf(0)
    private fun ui(action: () -> Unit) { handler.post { if (active && !player.disposed) action() } }
    private fun invoke(target: Any, name: String) { target.javaClass.getMethod(name).invoke(target) }
    private fun callback(type: String, action: (String, Array<out Any?>?) -> Unit): Any {
        val cls = Class.forName(type)
        return Proxy.newProxyInstance(cls.classLoader, arrayOf(cls)) { proxy, method, args ->
            when (method.name) {
                "toString" -> "CitrusDlnaCallback"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> { action(method.name, args); null }
            }
        }
    }
    internal fun scan() {
        stopScan()
        val generation = scanGeneration
        devices.clear()
        status = "正在搜索设备…请让手机与电视连接同一局域网"
        scanJob = scope.launch {
            try {
                val cls = Class.forName("com.eliyar.bfdlna.SSDP.SSDPDevice")
                val listener = callback("com.eliyar.bfdlna.SSDP.SSDPDeviceInfoListener") { method, args ->
                    if (method == "finishParseServices") args?.firstOrNull()?.let { device -> ui {
                        if (generation == scanGeneration) {
                            val id = cls.getField("location").get(device)?.toString() ?: return@ui
                            if (devices.none { cls.getField("location").get(it)?.toString() == id }) devices.add(device)
                            status = "发现 ${devices.size} 台设备"
                        }
                    } }
                }
                // 不使用库中异步 start/refresh 组合；socket 的创建、收发和关闭由同一个任务持有。
                DatagramSocket().use { socket ->
                    socket.soTimeout = 300
                    val request = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\nMX: 3\r\nST: urn:schemas-upnp-org:service:AVTransport:1\r\n\r\n").toByteArray(Charsets.UTF_8)
                    socket.send(DatagramPacket(request, request.size, InetAddress.getByName("239.255.255.250"), 1900))
                    val deadline = System.nanoTime() + 6_000_000_000L
                    val seen = mutableSetOf<String>()
                    while (isActive && System.nanoTime() < deadline) {
                        val packet = DatagramPacket(ByteArray(8192), 8192)
                        try { socket.receive(packet) } catch (_: SocketTimeoutException) { continue }
                        val response = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                        try {
                            val device = cls.getConstructor(String::class.java).newInstance(response)
                            if (cls.getMethod("isValid").invoke(device) != true) continue
                            val location = cls.getField("location").get(device)?.toString() ?: continue
                            if (seen.add(location)) cls.getMethod("startParseXML", listener.javaClass.interfaces.first()).invoke(device, listener)
                        } catch (_: ReflectiveOperationException) { /* 忽略不完整的局域网设备响应。 */ }
                    }
                }
                ui {
                    if (generation == scanGeneration && devices.isEmpty()) status = "未发现设备，请确认电视已开启投屏后重新搜索"
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { ui { if (generation == scanGeneration) status = "搜索失败，请检查网络及宿主投屏组件后重试" } }
            catch (_: LinkageError) { ui { if (generation == scanGeneration) status = "投屏组件依赖不完整" } }
        }
    }
    internal fun stopScan() {
        scanGeneration++
        scanJob?.cancel()
        scanJob = null
    }
    internal fun name(device: Any): String = device.javaClass.getField("friendlyName").get(device)?.toString().orEmpty().ifBlank { "未命名设备" }
    internal fun connect(device: Any) {
        val url = player.video.url.orEmpty()
        val uri = android.net.Uri.parse(url)
        if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) {
            status = "电视需要能访问的 HTTP(S) 视频地址，本地文件暂不支持直接投屏"
            return
        }
        try {
            val cls = Class.forName("com.eliyar.bfdlna.Services.AVTransportManager")
            val target = cls.getConstructor(device.javaClass).newInstance(device)
            if (target.javaClass.getField("service").get(target) == null) {
                status = "该设备未提供媒体播放服务"; return
            }
            transport = target
            val pollTarget = cls.getConstructor(device.javaClass).newInstance(device)
            query = pollTarget
            position = 0
            duration = 0
            selected = name(device)
            status = "正在连接 $selected…"
            val listenerType = Class.forName("com.eliyar.bfdlna.DLNARequestCallBack")
            val listener = callback(listenerType.name) { method, _ -> ui {
                if (transport === target) status = if (method == "onSuccess") "电视已响应控制请求" else "投屏请求失败，请检查电视和网络"
            } }
            target.javaClass.getMethod("setCallBack", listenerType).invoke(target, listener)
            val queryListener = callback(listenerType.name) { method, args ->
                if (method == "onSuccess") {
                    val data = args?.firstOrNull() as? Map<*, *>
                    ui {
                        if (query === pollTarget) {
                            position = seconds(data?.get("RelTime")?.toString())
                            duration = seconds(data?.get("TrackDuration")?.toString())
                        }
                    }
                }
            }
            pollTarget.javaClass.getMethod("setCallBack", listenerType).invoke(pollTarget, queryListener)
            target.javaClass.getMethod("SetAVTransportURI", String::class.java).invoke(target, url)
        } catch (_: Exception) { status = "无法连接设备，请重新搜索" }
    }
    internal fun control(action: String) {
        try { transport?.let { invoke(it, action) } }
        catch (_: Exception) { status = "设备控制失败" }
    }
    internal fun seek(fraction: Float) {
        try { transport?.let { it.javaClass.getMethod("seek", Int::class.javaObjectType).invoke(it, (duration * fraction).toInt()) } }
        catch (_: Exception) { status = "调整投屏进度失败" }
    }
    internal fun poll() {
        try { query?.let { invoke(it, "getPositionInfo") } }
        catch (_: Exception) { status = "无法读取电视进度" }
    }
    internal fun dispose() {
        active = false
        stopScan()
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        try {
            val type = Class.forName("com.eliyar.bfdlna.DLNARequestCallBack")
            transport?.javaClass?.getMethod("setCallBack", type)?.invoke(transport, null)
            query?.javaClass?.getMethod("setCallBack", type)?.invoke(query, null)
        } catch (_: Exception) { }
    }
    private fun seconds(value: String?): Int {
        val parts = value?.split(':')?.map { it.toIntOrNull() ?: return 0 } ?: return 0
        return if (parts.size == 3) (parts[0] * 3600L + parts[1] * 60L + parts[2]).coerceIn(0, Int.MAX_VALUE.toLong()).toInt() else 0
    }
}

@Composable
internal fun CastPanel(p: CitrusPlayer) = with(p) {
    val session = castSession
    DisposableEffect(session) { onDispose { session.stopScan() } }
    LaunchedEffect(session) {
        session.scan()
        while (true) { delay(2000); session.poll() }
    }
    Label(session.status, ink = muted, lines = 4)
    ActionButton("重新搜索") { session.scan() }
    session.devices.forEach { device ->
        Label(session.name(device), ink = ink, modifier = Modifier.fillMaxWidth().clickable { session.connect(device) }.padding(16.dp))
    }
    if (session.selected.isNotBlank()) {
        Section("正在控制 · ${session.selected}")
        Label("${clock(session.position * 1000L)} / ${clock(session.duration * 1000L)}", ink = accent)
        Track("投屏进度", if (session.duration > 0) session.position.toFloat() / session.duration else 0f,
            Modifier.fillMaxWidth(), enabled = session.duration > 0, light = !fullscreen) { session.seek(it) }
        ActionButton("播放") { session.control("play") }
        ActionButton("暂停") { session.control("pause") }
        ActionButton("停止投屏") { session.control("stop") }
        Label("关闭此面板不会停止电视播放。", ink = muted)
    }
}
