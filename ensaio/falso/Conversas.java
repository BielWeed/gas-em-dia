package com.whatsapp.w4b;
import android.app.*; import android.content.*; import android.util.Log; import org.json.*;
final class Conversas {
    static final String TAG = "FALSO";
    static synchronized void junta(Context c, String chat, String nome, String texto, boolean dono, String origem) {
        try {
            SharedPreferences p = c.getSharedPreferences("conversas", 0);
            JSONObject o = new JSONObject(p.getString(chat, "{\"m\":[]}"));
            if (nome != null) o.put("nome", nome);
            JSONArray m = o.getJSONArray("m");
            long t = System.currentTimeMillis();
            if (m.length() > 0) t = Math.max(t, m.getJSONObject(m.length() - 1).getLong("t") + 1);
            m.put(new JSONObject().put("x", texto).put("t", t).put("d", dono));
            while (m.length() > 7) m.remove(0);
            p.edit().putString(chat, o.toString()).commit();
            Log.i(TAG, new JSONObject().put("de", origem).put("chat", chat).put("t", t).put("texto", texto).toString());
            publica(c, chat, o);
        } catch (JSONException e) { throw new RuntimeException(e); }
    }
    static void publica(Context c, String chat, JSONObject o) throws JSONException {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("msg", "Mensagens", NotificationManager.IMPORTANCE_DEFAULT));
        Person eu = new Person.Builder().setName("Você").setKey("self").build();
        Person cliente = new Person.Builder().setName(o.optString("nome", "Cliente")).setKey("chave-" + chat).build();
        Notification.MessagingStyle s = new Notification.MessagingStyle(eu).setGroupConversation(false);
        JSONArray m = o.getJSONArray("m");
        for (int i = 0; i < m.length(); i++) {
            JSONObject x = m.getJSONObject(i);
            s.addMessage(new Notification.MessagingStyle.Message(x.getString("x"), x.getLong("t"), x.getBoolean("d") ? eu : cliente));
        }
        Intent r = new Intent(c, Resposta.class).setAction("r." + chat).putExtra("chat", chat);
        PendingIntent pi = PendingIntent.getBroadcast(c, chat.hashCode(), r, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
        Notification.Action a = new Notification.Action.Builder(null, "Responder", pi)
            .addRemoteInput(new RemoteInput.Builder("resposta").setLabel("Responder").build())
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build();
        nm.notify(chat, 1, new Notification.Builder(c, "msg").setSmallIcon(android.R.drawable.ic_dialog_email)
            .setStyle(s).setShortcutId("conversa-" + chat).setOnlyAlertOnce(true).addAction(a).build());
    }
}
