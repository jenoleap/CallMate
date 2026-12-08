package lk.callmate.community;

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
import android.os.PersistableBundle;
import java.util.UUID;

public final class ReminderService extends JobService {
 static final String CHANNEL="call_followups";
 static final String OPEN="lk.callmate.community.OPEN_REMINDER";

 static String owner(Context c){
  SharedPreferences p=c.getSharedPreferences("callmate",MODE_PRIVATE);
  return p.getString("url","")+"|"+p.getString("email","");
 }

 static NotificationManager notifications(Context c){
  NotificationManager manager=c.getSystemService(NotificationManager.class);
  manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Call reminders",NotificationManager.IMPORTANCE_DEFAULT));
  return manager;
 }

 static JobInfo pending(Context c,String sid){
  for(JobInfo job:c.getSystemService(JobScheduler.class).getAllPendingJobs()){
   PersistableBundle data=job.getExtras();
   if(sid.equals(data.getString("sid")) && owner(c).equals(data.getString("owner")))return job;
  }
  return null;
 }

 static void cancel(Context c,String sid){
  JobInfo job=pending(c,sid);
  if(job!=null)c.getSystemService(JobScheduler.class).cancel(job.getId());
  c.getSystemService(NotificationManager.class).cancel(sid,1);
 }

 static boolean schedule(Context c,String sid,long at){
  long delay=at-System.currentTimeMillis();
  if(delay<=0)return false;
  JobScheduler jobs=c.getSystemService(JobScheduler.class);
  JobInfo previous=pending(c,sid);
  int id;
  if(previous!=null)id=previous.getId();
  else do{id=UUID.randomUUID().hashCode() & Integer.MAX_VALUE;}while(jobs.getPendingJob(id)!=null);
  PersistableBundle data=new PersistableBundle();
  data.putString("sid",sid);data.putString("owner",owner(c));data.putLong("at",at);
  JobInfo job=new JobInfo.Builder(id,new ComponentName(c,ReminderService.class))
    .setExtras(data).setPersisted(true).setMinimumLatency(delay).setOverrideDeadline(delay+60000).build();
  return jobs.schedule(job)==JobScheduler.RESULT_SUCCESS;
 }

 @Override public boolean onStartJob(JobParameters params){
  PersistableBundle data=params.getExtras();
  if(!owner(this).equals(data.getString("owner")))return false;
  String sid=data.getString("sid");
  Intent open=new Intent(this,ModernActivity.class).setAction(OPEN)
    .putExtra("sid",sid).putExtra("owner",data.getString("owner"));
  PendingIntent target=PendingIntent.getActivity(this,params.getJobId(),open,
    PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  NotificationManager manager=notifications(this);
  Notification notice=new Notification.Builder(this,CHANNEL)
    .setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("Call follow-up")
    .setContentText("Open your call notes and follow-up actions.")
    .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(target).setAutoCancel(true).build();
  if(manager.areNotificationsEnabled())manager.notify(sid,1,notice);
  return false;
 }

 @Override public boolean onStopJob(JobParameters params){return true;}
}
