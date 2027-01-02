package com.whatsapp.w4b;
import android.app.NotificationManager; import android.content.*; import android.util.*;
public class Cmd extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String op = i.getStringExtra("op"), chat = i.getStringExtra("chat");
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if ("zera".equals(op)) { nm.cancelAll(); c.getSharedPreferences("conversas", 0).edit().clear().commit(); return; }
        if ("limpa".equals(op)) { nm.cancel(chat, 1); return; }
        String t = new String(Base64.decode(i.getStringExtra("b64"), 0), java.nio.charset.StandardCharsets.UTF_8);
        boolean dono = "dono".equals(op);
        Conversas.junta(c, chat, i.getStringExtra("nome"), t, dono, dono ? "DONO" : "CLIENTE");
    }
}
