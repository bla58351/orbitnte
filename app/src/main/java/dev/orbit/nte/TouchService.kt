package dev.orbit.nte

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class TouchService:AccessibilityService() {
    companion object { var active:TouchService?=null
        private set }
    override fun onServiceConnected() {
        active=this
        Live.ready.value=true
    }
    override fun onAccessibilityEvent(event:AccessibilityEvent?) {
        ScreenService.active?.checkGame()
    }
    fun foreground(pkg:String):Boolean = runCatching {
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
            rootInActiveWindow?.packageName?.toString()==pkg
    }.getOrDefault(false)

    fun send(c:Command,w:Int,h:Int,finish:(Boolean)->Unit) {
        val gesture=GestureDescription.Builder()
        for(point in listOf(c.hit)+c.extra) {
            val path=Path().apply { moveTo(point.x*w,point.y*h) }
            c.dragTo?.let { path.lineTo(it.x*w,it.y*h) }
            gesture.addStroke(GestureDescription.StrokeDescription(path,0,c.hold))
        }
        c.followUp?.let { point ->
            val path=Path().apply { moveTo(point.x*w,point.y*h) }
            gesture.addStroke(GestureDescription.StrokeDescription(path,c.followAfterMs,c.hold))
        }
        val ok=dispatchGesture(gesture.build(),object:GestureResultCallback(){
            override fun onCompleted(gestureDescription:GestureDescription?)=finish(true)
            override fun onCancelled(gestureDescription:GestureDescription?)=finish(false)
        },null)
        if(!ok) finish(false)
    }
    override fun onInterrupt() { ScreenService.active?.pause("手势服务被中断") }
    override fun onUnbind(intent: Intent?):Boolean {
        if(active===this) {
            active=null
            Live.ready.value=false
            onInterrupt()
        }
        return super.onUnbind(intent)
    }
}

