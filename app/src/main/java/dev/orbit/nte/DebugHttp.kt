package dev.orbit.nte

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** One bounded request per connection. Only accept connections on IPv4 loopback. */
internal class DebugHttp(
    token:String,
    private val query:(String,Long)->String,
    private val failed:()->Unit,
    private val frames:()->DebugFrames?={null}
):Closeable {
    private val secret="Bearer $token".toByteArray()
    private val server=ServerSocket(0,8,InetAddress.getByName("127.0.0.1"))
    val port=server.localPort
    private val timer=Executors.newSingleThreadScheduledExecutor()
    private val clients=ConcurrentHashMap.newKeySet<Socket>()
    private val streams=java.util.concurrent.Semaphore(2)

    fun start() {
        thread(name="Orbit diagnostics",isDaemon=true) {
            try {
                while(!server.isClosed) {
                    val client=server.accept()
                    if(clients.size>=5) { client.close(); continue }
                    clients.add(client)
                    if(server.isClosed) { client.close(); break }
                    thread(name="Orbit debug client",isDaemon=true) {
                        try {
                            client.use {
                                val deadline=deadline(client)
                                try { serve(it) { deadline.cancel(false) } }
                                finally { deadline.cancel(false) }
                            }
                        } catch(_:IOException) { /* Disconnected or timed out. */ }
                        catch(_:java.util.concurrent.RejectedExecutionException) { /* Server closing. */ }
                        finally { clients.remove(client) }
                    }
                }
            } catch(_:Exception) {
                if(!server.isClosed) failed()
            } finally { close() }
        }
    }

    override fun close() {
        server.close()
        for(client in clients) runCatching { client.close() }
        timer.shutdownNow()
    }

    private fun deadline(client:Socket)=timer.schedule({ runCatching { client.close() } },4,TimeUnit.SECONDS)

    private fun sendFrame(client:Socket,frame:DebugFrame,part:Boolean) {
        val head=(if(part) "--orbit\r\n" else "HTTP/1.1 200 OK\r\nCache-Control: no-store\r\nConnection: close\r\n")+
            "Content-Type: image/jpeg\r\nContent-Length: ${frame.jpeg.size}\r\n"+
            "X-Frame-Id: ${frame.id}\r\nX-Captured-Ms: ${frame.timeMs}\r\n"+
            "X-Width: ${frame.width}\r\nX-Height: ${frame.height}\r\n\r\n"
        client.getOutputStream().apply {
            write(head.toByteArray())
            write(frame.jpeg)
            if(part) write("\r\n".toByteArray())
            flush()
        }
    }

    private fun stream(client:Socket,source:DebugFrames,connected:()->Unit) {
        val out=client.getOutputStream()
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=orbit\r\n"+
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
        connected()
        var last=0L
        var idle=0
        while(!client.isClosed && !source.closed && idle<400) {
            val frame=source.next(last)
            if(frame==null) { Thread.sleep(25); idle++; continue }
            val timeout=deadline(client)
            try {
                if(source.closed) break
                sendFrame(client,frame,true)
                last=frame.id
                idle=0
            } finally { timeout.cancel(false) }
        }
        if(!client.isClosed) out.write("--orbit--\r\n".toByteArray())
    }

    private fun serve(client:Socket,connected:()->Unit) {
        fun reply(status:String,body:String) {
            val bytes=body.toByteArray()
            val head="HTTP/1.1 $status\r\nContent-Type: application/json; charset=utf-8\r\n"+
                "Cache-Control: no-store\r\nConnection: close\r\nContent-Length: ${bytes.size}\r\n\r\n"
            client.getOutputStream().apply { write(head.toByteArray()); write(bytes); flush() }
        }
        fun error(status:String,reason:String)=reply(status,"{\"error\":\"$reason\"}")
        val input=client.getInputStream().buffered()
        val buf=StringBuilder()
        while(!buf.endsWith("\r\n\r\n")) {
            if(buf.length>=8192) return error("431 Request Header Fields Too Large","headers_too_large")
            val c=input.read()
            if(c<0) return
            buf.append(c.toChar())
        }
        val lines=buf.toString().split("\r\n")
        val parts=lines.first().split(' ')
        if(parts.size!=3 || parts[2] !in listOf("HTTP/1.0","HTTP/1.1"))
            return error("400 Bad Request","bad_request")
        val auth=lines.drop(1).filter { it.startsWith("Authorization:",true) }.singleOrNull()
            ?.substringAfter(':')?.trim()?.toByteArray()
        if(auth==null || !MessageDigest.isEqual(auth,secret)) return error("401 Unauthorized","unauthorized")
        if(parts[0]!="GET") return error("405 Method Not Allowed","read_only")
        val path=parts[1].substringBefore('?')
        if(path=="/v1/frame.jpg" || path=="/v1/stream.mjpeg") {
            val single=path=="/v1/frame.jpg"
            val id=if('?' !in parts[1]) 0L else {
                val arg=parts[1].substringAfter('?')
                if(!single || !arg.matches(Regex("id=[1-9][0-9]{0,17}")))
                    return error("400 Bad Request","invalid_query")
                arg.substringAfter('=').toLong()
            }
            val source=frames() ?: return error("409 Conflict","frames_inactive")
            if(single) {
                val frame=source.get(id) ?: return error("404 Not Found","frame_unavailable")
                if(!source.closed) sendFrame(client,frame,false)
            } else {
                if(!streams.tryAcquire()) return error("429 Too Many Requests","stream_limit")
                try { stream(client,source,connected) } finally { streams.release() }
            }
            return
        }
        if(path !in listOf("/v1/status","/v1/config","/v1/events","/v1/snapshot"))
            return error("404 Not Found","unknown_endpoint")
        var after=0L
        if('?' in parts[1]) {
            val param=parts[1].substringAfter('?')
            if(path !in listOf("/v1/events","/v1/snapshot") || !param.matches(Regex("after=[0-9]{1,18}")))
                return error("400 Bad Request","invalid_query")
            after=param.substringAfter('=').toLong()
        }
        val body=try { query(path,after) } catch(_:Exception) {
            return error("503 Service Unavailable","snapshot_unavailable")
        }
        reply("200 OK",body)
    }
}
