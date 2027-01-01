package io.github.isaacbentura.coffretaseur;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Vérifie plusieurs fois par jour si un document expire dans 3 mois. Le coffre étant fermé, seuls un
 * numéro sans signification et la date sont lisibles ici : jamais le nom ni le type du document.
 */
public class ReminderJob extends JobService {
    private static final String CHANNEL = "expiration";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("rappels", MODE_PRIVATE); }

    /** Remplace la liste. Une date déjà à moins de 3 mois est signalée dans l'application, pas par une notification. */
    static synchronized void sync(Context c, JSONArray list) throws JSONException {
        Set<String> old = prefs(c).getStringSet("dates", new HashSet<>());
        Set<String> oldDone = prefs(c).getStringSet("faits", new HashSet<>());
        Set<String> all = new HashSet<>();
        Set<String> done = new HashSet<>();
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.getJSONObject(i);
            String k = o.getString("d") + " " + o.getString("id");
            all.add(k);
            if (oldDone.contains(k) || !old.contains(k) && Due.reached(o.getString("d"), LocalDate.now())) done.add(k);
        }
        prefs(c).edit().putStringSet("dates", all).putStringSet("faits", done).commit();
        JobScheduler s = c.getSystemService(JobScheduler.class);
        if (all.isEmpty()) s.cancel(1);
        else if (s.getPendingJob(1) == null) {
            s.schedule(new JobInfo.Builder(1, new ComponentName(c, ReminderJob.class))
                    .setPeriodic(4 * 3600_000L).setPersisted(true).build());
        }
    }

    private static synchronized void check(Context c) {
        int hour = LocalTime.now().getHour();
        NotificationManager m = c.getSystemService(NotificationManager.class);
        if (hour < 8 || hour >= 21 || !m.areNotificationsEnabled()) return;
        Set<String> done = new HashSet<>(prefs(c).getStringSet("faits", new HashSet<>()));
        int n = 0;
        boolean onTime = true;
        for (String k : prefs(c).getStringSet("dates", new HashSet<>())) {
            String d = k.substring(0, 10);
            if (done.contains(k) || !Due.reached(d, LocalDate.now())) continue;
            onTime &= Due.onTime(d, LocalDate.now());
            done.add(k);
            n++;
        }
        if (n == 0) return;
        m.createNotificationChannel(new NotificationChannel(CHANNEL, c.getString(R.string.due_channel),
                NotificationManager.IMPORTANCE_DEFAULT));
        int text = n > 1 ? R.string.due_many : onTime ? R.string.due_one : R.string.due_soon;
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        m.notify(1, new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notif)
                .setColor(0xff1F5FE0).setContentTitle(c.getString(text)).setContentText(c.getString(R.string.due_open))
                .setContentIntent(PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true).build());
        prefs(c).edit().putStringSet("faits", done).commit();
    }

    @Override public boolean onStartJob(JobParameters p) { check(this); return false; }
    @Override public boolean onStopJob(JobParameters p) { return false; }
}
