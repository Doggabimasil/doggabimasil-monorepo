package kr.doggabi.masil.site;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import kr.doggabi.masil.chat.AiDevConfig;
public class PresenceSmokeRunner extends Instrumentation {
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            Intent intent=getTargetContext().getPackageManager().getLaunchIntentForPackage(getTargetContext().getPackageName());
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivitySync(intent);
            PresenceGate gate=PresenceGate.forBuild(getTargetContext(),AiDevConfig.load(getTargetContext()));
            if(gate.currentPresence("JEONGNEUNG",()->true)!=null) throw new AssertionError("Cancellation ignored");
            Presence p=gate.currentPresence("JEONGNEUNG",()->false);
            if(p==null) throw new AssertionError("No fresh GPS fix");
            if(Math.abs(p.latitude-37.60218)>.0001 || Math.abs(p.longitude-127.00566)>.0001)
                throw new AssertionError("Device GPS was replaced by synthetic coordinates");
            if(java.time.Instant.parse(p.measuredAt).isBefore(java.time.Instant.now().minusSeconds(20)))
                throw new AssertionError("Stale measurement");
            if(gate.check("JEONGNEUNG") != PresenceGate.Verdict.ON_SITE) throw new AssertionError("Playback blocked at Jeongneung");
            if(gate.check("UIREUNG") != PresenceGate.Verdict.OFF_SITE) throw new AssertionError("Wrong site playback allowed");
            result.putString("stream","PASS: playback ON_SITE for Jeongneung and OFF_SITE for Uireung; cancellation; emulator GPS used despite legacy synthetic config; fresh measured timestamp\n");
            finish(-1,result);
        } catch(Throwable e) { result.putString("stream","FAIL: "+e.getClass().getSimpleName()+": "+e.getMessage()+"\n"); finish(0,result); }
    }
}
