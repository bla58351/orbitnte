package dev.orbit.nte

import java.net.Socket
import org.junit.Assert.*
import org.junit.Test

class DebugHttpTest {
    private fun request(port:Int,target:String,auth:String="Bearer test",method:String="GET"):String =
        Socket("127.0.0.1",port).use {
            it.soTimeout=3000
            it.getOutputStream().write("$method $target HTTP/1.1\r\nAuthorization: $auth\r\n\r\n".toByteArray())
            it.getInputStream().bufferedReader().readText()
        }

    @Test fun authenticationAndRoutes() {
        var calls=0
        DebugHttp("test",{ path,n -> calls++; "$path $n 测试" },{ fail() }).use { s ->
            s.start()
            fun code(status:Int,response:String)=assertTrue(response.startsWith("HTTP/1.1 $status "))
            code(401,request(s.port,"/v1/status",""))
            code(401,request(s.port,"/v1/status","Bearer test\r\nAuthorization: Bearer test"))
            code(405,request(s.port,"/v1/status",method="POST"))
            code(404,request(s.port,"/v1/start"))
            code(400,request(s.port,"/v1/events?after=-1"))
            code(400,request(s.port,"/v1/status?token=x"))
            assertEquals(0,calls)
            val response=request(s.port,"/v1/events?after=27")
            code(200,response)
            assertTrue(response.endsWith("/v1/events 27 测试"))
            assertTrue(response.contains("Cache-Control: no-store"))
            assertEquals(1,calls)
        }
    }

    @Test fun frameRoutesAndConcurrentEvents() {
        val cache=DebugFrames()
        var enabled=false
        DebugHttp("test",{ _,_->"{}" },{ fail() },{ if(enabled) cache else null }).use { server ->
            server.start()
            val port=server.port
            assertTrue(request(port,"/v1/frame.jpg","bad").contains("401 Unauthorized"))
            assertTrue(request(port,"/v1/stream.mjpeg","bad").contains("401 Unauthorized"))
            assertTrue(request(port,"/v1/frame.jpg").contains("409 Conflict"))
            enabled=true
            cache.publish(DebugFrame(7,123,1200,540,"sample".toByteArray()))
            assertTrue(request(port,"/v1/frame.jpg?id=0").contains("400 Bad Request"))
            assertTrue(request(port,"/v1/frame.jpg?id=6").contains("404 Not Found"))
            assertTrue(request(port,"/v1/frame.jpg?id=7").endsWith("\r\n\r\nsample"))
            Socket("127.0.0.1",port).use { sock ->
                sock.soTimeout=3000
                sock.getOutputStream().write("GET /v1/stream.mjpeg HTTP/1.1\r\nAuthorization: Bearer test\r\n\r\n".toByteArray())
                val reader=sock.getInputStream().bufferedReader()
                val headers=generateSequence { reader.readLine() }.takeWhile { it!="sample" }.toList()
                assertTrue(headers.contains("X-Frame-Id: 7"))
                assertTrue(headers.contains("X-Captured-Ms: 123"))
                assertTrue(request(port,"/v1/events").endsWith("{}"))
                cache.close()
                assertEquals("--orbit--",reader.readLine())
            }
        }
    }

    @Test fun historyBoundedAndRevoked() {
        val cache=DebugFrames()
        for(i in 1..40) cache.publish(DebugFrame(i.toLong(),0,1,1,byteArrayOf(1)))
        assertNull(cache.get(8))
        assertEquals(9L,cache.next(1)?.id)
        assertEquals(40L,cache.next(0)?.id)
        cache.publish(DebugFrame(41,0,1,1,ByteArray(4*1024*1024)))
        assertNull(cache.get(40))
        cache.close()
        cache.publish(DebugFrame(42,0,1,1,byteArrayOf(1)))
        assertNull(cache.get())
    }

    @Test fun failedQueryDoesNotLeakOrStopServer() {
        val s=DebugHttp("test",{ path,_ -> if(path=="/v1/config") error("private") else "{}" },{ fail() })
        val port=s.port
        s.use {
            it.start()
            val response=request(port,"/v1/config")
            assertTrue(response.startsWith("HTTP/1.1 503"))
            assertFalse(response.contains("private"))
            assertTrue(request(port,"/v1/snapshot").endsWith("{}"))
        }
        assertTrue(runCatching { request(port,"/v1/status") }.isFailure)
    }
}
