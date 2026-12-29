package dev.orbit.nte

/** Per-run, in-memory JPEG history. A stopped producer cannot publish into a later run. */
internal data class DebugFrame(val id:Long,val timeMs:Long,val width:Int,val height:Int,val jpeg:ByteArray)

internal class DebugFrames {
    private val frames=ArrayDeque<DebugFrame>()
    private var bytes=0
    @Volatile var closed=false
        private set

    @Synchronized fun publish(frame:DebugFrame) {
        if(closed || frame.id <= (frames.lastOrNull()?.id ?: 0) || frame.jpeg.size>MAX_BYTES) return
        frames.addLast(frame)
        bytes+=frame.jpeg.size
        while(frames.size>32 || bytes>MAX_BYTES) bytes-=frames.removeFirst().jpeg.size
    }

    @Synchronized fun get(id:Long=0):DebugFrame? =
        if(id==0L) frames.lastOrNull() else frames.firstOrNull { it.id==id }

    @Synchronized fun next(after:Long):DebugFrame? =
        if(after==0L) frames.lastOrNull() else frames.firstOrNull { it.id>after }

    @Synchronized fun close() {
        closed=true
        frames.clear()
        bytes=0
    }

    private companion object { const val MAX_BYTES=4*1024*1024 }
}
