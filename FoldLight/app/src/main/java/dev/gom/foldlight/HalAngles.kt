package dev.gom.foldlight

internal data class HalAngle(val ns:Long,val channel:Int,val degrees:Float) {
    val name get()=if (channel==1) "folding_angle" else "lid_angle_fusion"
}

// Both Samsung messages are sent under sensors-hal. For fusion the first
// field is a posture identifier, and the second field is the actual angle.
internal object HalParser {
    private val pattern=Regex("""\b(folding_angle|lid_angle_fusion)\s+ts=(\d{7,19})\s+ns\s+value\s*\[\s*(-?\d+(?:\.\d+)?)\s*/\s*(-?\d+(?:\.\d+)?)\s*(?:/|\])""")
    fun parse(line:String):HalAngle? {
        val m=pattern.find(line.replace('\u00a0',' ')) ?: return null
        val first=m.groupValues[1]=="folding_angle"
        val stamp=m.groupValues[2].toLongOrNull() ?: return null
        val angle=m.groupValues[if(first) 3 else 4].toFloatOrNull() ?: return null
        if (angle !in 0f..180f || stamp<=0) return null
        return HalAngle(stamp,if(first) 1 else 2,angle)
    }
}

internal class HalWindow(private val startNs:Long) {
    var last:HalAngle?=null
        private set
    fun accept(v:HalAngle,nowNs:Long):Boolean {
        if (v.channel !in 1..2 || v.degrees !in 0f..180f || v.ns<startNs ||
            nowNs-v.ns !in -100_000_000L..800_000_000L) return false
        val prev=last
        if (prev!=null) {
            val dt=v.ns-prev.ns
            if(dt<=0L) return false
            val endpoint=(v.degrees>=FLAT_AT && prev.degrees<FLAT_AT) ||
                (v.degrees==0f && prev.degrees>0f)
            if (!endpoint && (dt<2_000_000L || (prev.degrees==v.degrees && dt<40_000_000L))) return false
        }
        last=v
        return true
    }
}

// Keep an on-change sensor's last middle posture through a stationary hold.
// Never let a drifting gyro or a late 90° bucket replace a measured angle.
internal class AnglePriority {
    var measured:HalAngle?=null
        private set
    var pending:Float?=null
        private set
    fun direct(v:HalAngle) {
        measured=v
        pending=null
    }
    fun allowLocal(p:Pose,now:Long):Boolean {
        val last=measured ?: return true
        if (p.estimated || intermediate(p.degrees)) {
            if (intermediate(last.degrees) || now-last.ns<350_000_000L) return false
        } else if (intermediate(last.degrees) && now-last.ns<350_000_000L) {
            // The public sensor may announce flat around 163°. Give the
            // precise stream a chance to finish, but always recover touch.
            pending=p.degrees
            return false
        }
        clear()
        return true
    }
    fun clear() { measured=null; pending=null }
}
