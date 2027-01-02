package com.whatsapp.w4b;
import android.app.RemoteInput; import android.content.*; import android.os.Bundle;
public class Resposta extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        Bundle b = RemoteInput.getResultsFromIntent(i);
        CharSequence t = b == null ? null : b.getCharSequence("resposta");
        Conversas.junta(c, i.getStringExtra("chat"), null, String.valueOf(t), true, "ROBO");
    }
}
