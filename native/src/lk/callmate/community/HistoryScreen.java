package lk.callmate.community;

import android.app.AlertDialog;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.Locale;
import org.json.*;

/** Call detail presentation and authenticated, private-cache audio playback. */
final class HistoryScreen {
 final ModernActivity a; final Ui u; final Handler handler=new Handler(Looper.getMainLooper());
 MediaPlayer player; Button play; SeekBar seek; TextView elapsed; File audio;
 volatile boolean closed; boolean loading,prepared;
 HistoryScreen(ModernActivity activity){a=activity;u=a.u;}
 String time(int seconds){return String.format(Locale.ROOT,"%02d:%02d",Math.max(0,seconds)/60,Math.max(0,seconds)%60);}
 void render(JSONObject call){
  u.link(a.body,"‹  Back to inbox",()->a.show("messages"));
  a.heading(call.optString("direction","Call")+" call",a.pretty(call.optString("number","Unknown caller")),call.optString("created_at").replace('T',' ').replace("+00:00"," UTC"));
  a.body.addView(u.pill(call.optString("status","Saved"),call.optString("status").equals("completed")),new LinearLayout.LayoutParams(-2,-2));u.gap(a.body,20);
  LinearLayout summary=u.card(a.body,Ui.MINT);u.section(summary,"At a glance");
  String note=call.optString("summary");TextView summaryText=u.text(note.isEmpty()?"No summary yet. Refresh after the conversation ends.":note,16,Ui.INK,false);summaryText.setTextIsSelectable(true);summary.addView(summaryText);
  followUp(call);
  LinearLayout recording=u.card(a.body,Ui.PAPER);u.section(recording,"Call recording");
  JSONObject rec=call.optJSONObject("recording");String status=rec==null?"unavailable":rec.optString("status");
  if(status.equals("completed")){
   recording.addView(u.text("Listen back to the conversation",13,Ui.SUB,false));
   elapsed=u.text("00:00  /  "+time(rec.optInt("duration")),13,Ui.TEAL,true);u.gap(recording,18);recording.addView(elapsed);
   seek=new SeekBar(a);seek.setContentDescription("Recording playback position");seek.setEnabled(false);recording.addView(seek,new LinearLayout.LayoutParams(-1,u.d(42)));
   seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int value,boolean fromUser){if(fromUser&&player!=null){player.seekTo(value);updateTime();}}});
   play=u.button(recording,"▶  Play recording",true,()->{if(player==null)download(call.optString("sid"));else if(player.isPlaying())pause();else{player.start();play.setText("Ⅱ  Pause recording");tick();}});
  }else{
   String message=status.equals("pending")||status.equals("in-progress")?"Recording is being prepared. Refresh after the call ends.":status.equals("failed")||status.equals("absent")?"A recording could not be saved for this call.":"This call has no saved recording. New assistant calls are recorded automatically.";
   recording.addView(u.text(message,14,Ui.SUB,false));
  }
  u.gap(a.body,8);u.section(a.body,"Conversation");
  a.body.addView(u.text("Automatic transcript · Some words may be inaccurate",12,Ui.SUB,false));u.gap(a.body,18);
  JSONArray turns=call.optJSONArray("conversation");
  if(turns==null||turns.length()==0){LinearLayout empty=u.card(a.body,Ui.PAPER);empty.addView(u.text("No conversation captured",16,Ui.INK,true));u.gap(empty,8);empty.addView(u.text("Spoken messages will appear here once your assistant and caller begin talking.",14,Ui.SUB,false));}
  else for(int i=0;i<turns.length();i++){
   JSONObject turn=turns.optJSONObject(i);if(turn==null)continue;boolean assistant=turn.optString("speaker").equals("Assistant");
   LinearLayout bubble=u.col();bubble.setPadding(u.d(18),u.d(16),u.d(18),u.d(18));bubble.setBackground(u.bg(assistant?Ui.MINT:Ui.PAPER,20));
   LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);bp.bottomMargin=u.d(12);if(assistant)bp.leftMargin=u.d(22);else bp.rightMargin=u.d(22);a.body.addView(bubble,bp);
   LinearLayout top=u.row();TextView who=u.text(assistant?"Callmate · AI":"Caller",12,assistant?Ui.TEAL:Ui.SUB,true);top.addView(who,new LinearLayout.LayoutParams(0,-2,1));top.addView(u.text(time(turn.optInt("seconds")),11,Ui.SUB,false));bubble.addView(top);u.gap(bubble,10);
   TextView words=u.text(turn.optString("text").trim(),16,Ui.INK,false);words.setLineSpacing(u.d(5),1);words.setTextIsSelectable(true);bubble.addView(words);
  }
  u.link(a.body,"Refresh call details",()->a.refreshConversation());
  u.link(a.body,"Delete from inbox",()->new AppDialog.Builder(a).setTitle("Delete this call from your inbox?").setMessage("Removes this app's transcript, summary and recording link. The provider's stored recording is managed in Twilio.").setNegativeButton("Keep",null).setPositiveButton("Delete",(d,w)->a.request("POST","/api/messages/"+call.optString("sid")+"/delete",new JSONObject(),r->{ReminderService.cancel(a,call.optString("sid"));a.show("messages");a.loadMessages();})).show());
 }
 void followUp(JSONObject call){
  LinearLayout panel=u.card(a.body,Ui.PAPER);
  panel.setBackground(u.prismSurface(Ui.PAPER,20));
  u.section(panel,"Follow-up");
  String saved=call.optString("personal_note");
  if(!saved.isEmpty()){
   TextView preview=u.text(saved,16,Ui.INK,false);
   preview.setTextIsSelectable(true);
   panel.addView(preview);
  }
  u.button(panel,saved.isEmpty()?"Add personal note":"Edit personal note",false,()->editNote(call));
  String sid=call.optString("sid");
  android.app.job.JobInfo pending=ReminderService.pending(a,sid);
  if(pending!=null){
   String when=java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(pending.getExtras().getLong("at")));
   panel.addView(u.text("Reminder · "+when,14,Ui.TEAL,true));
   u.link(panel,"Cancel reminder",()->{ReminderService.cancel(a,sid);a.show("detail");});
  }
  u.button(panel,pending==null?"Set reminder":"Change reminder",false,()->beginReminder(call));

  String number=call.optString("number");
  if(!number.matches("[+][1-9][0-9]{7,14}"))return;
  u.button(panel,"Call again",true,()->prepareCall(call,false));
  String status=call.optString("status");
  boolean failed=java.util.Arrays.asList("failed","busy","no-answer","canceled","cancelled").contains(status);
  u.button(panel,failed?"Reschedule failed call":"Schedule a callback",false,()->prepareCall(call,true));
 }
 void editNote(JSONObject call){
  LinearLayout box=u.col();
  EditText edit=u.input(box,"Private note","What should you remember?",call.optString("personal_note"),
    android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
  edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4000)});
  edit.setMinLines(2);
  new AppDialog.Builder(a).setTitle("Personal note").setView(box).setNegativeButton("Cancel",null)
   .setPositiveButton("Save note",(d,w)->{
    try{
     JSONObject data=new JSONObject().put("note",edit.getText().toString());
     String sid=call.optString("sid");
     a.request("POST","/api/messages/"+sid+"/note",data,r->{
      if(a.selectedCall.optString("sid").equals(sid)){
       a.selectedCall.put("personal_note",r.getString("personal_note"));
       if(a.tab.equals("detail"))a.show("detail");
      }
      a.toast("Note saved");
     });
    }catch(JSONException e){a.toast("Could not save note");}
   }).show();
 }
 void beginReminder(JSONObject call){
  if(android.os.Build.VERSION.SDK_INT>=33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
   a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},312);
   return;
  }
  pickReminder(call);
 }
 void pickReminder(JSONObject call){
  android.app.NotificationManager manager=ReminderService.notifications(a);
  if(!manager.areNotificationsEnabled() || manager.getNotificationChannel(ReminderService.CHANNEL).getImportance()==0){
   new AppDialog.Builder(a).setTitle("Call reminders are muted").setMessage("You can save this follow-up in your calendar and choose an alert there.")
    .setPositiveButton("Use calendar",(d,w)->a.pickTime(at->calendarReminder(call,at))).setNegativeButton("Cancel",null).show();
   return;
  }
  a.pickTime(at->{
   if(ReminderService.schedule(a,call.optString("sid"),at)){
    a.toast("Reminder saved on this phone");a.show("detail");
   }else a.toast("Could not schedule reminder. Choose another time.");
  });
 }
 void calendarReminder(JSONObject call,long at){
  android.content.Intent event=new android.content.Intent(android.content.Intent.ACTION_INSERT,
    android.provider.CalendarContract.Events.CONTENT_URI);
  event.putExtra(android.provider.CalendarContract.Events.TITLE,"Call Mate follow-up");
  event.putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME,at);
  event.putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME,at+15*60*1000L);
  event.putExtra(android.provider.CalendarContract.Events.DESCRIPTION,"Call back "+call.optString("number"));
  try{a.startActivity(event);}catch(android.content.ActivityNotFoundException e){a.toast("Install a calendar app to save a reminder.");}
 }
 void prepareCall(JSONObject call,boolean schedule){
  a.draftNumber=call.optString("number");
  a.draftGoal=call.optString("goal");
  a.show("calls");
  if(a.draftGoal.trim().length()<3){a.currentGoal.requestFocus();a.toast("Add call instructions, then choose a time or start the call.");return;}
  if(schedule)a.chooseTime();else a.review(null);
 }
 void download(String sid){
  if(loading||closed)return;loading=true;play.setEnabled(false);play.setText("Loading recording…");
  String base=a.prefs.getString("url",""),token=a.readToken();
  a.io.execute(()->{
   File file=null;HttpURLConnection connection=null;
   try{
    file=File.createTempFile("call-recording-",".mp3",a.getCacheDir());
    connection=(HttpURLConnection)new URL(base+"/api/messages/"+sid+"/recording").openConnection();connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(12000);connection.setReadTimeout(60000);connection.setRequestProperty("Authorization","Bearer "+token);
    if(connection.getResponseCode()!=200)throw new IOException("Recording unavailable. Refresh and try again.");
    try(InputStream in=connection.getInputStream();OutputStream out=new FileOutputStream(file)){byte[] buffer=new byte[8192];int n,total=0;while((n=in.read(buffer))!=-1){total+=n;if(total>24000000||closed)throw new IOException("Download stopped");out.write(buffer,0,n);}}
    final File ready=file;a.runOnUiThread(()->{if(closed){ready.delete();return;}audio=ready;prepare();});file=null;
   }catch(Exception error){a.runOnUiThread(()->{if(!closed){loading=false;play.setEnabled(true);play.setText("Retry recording");elapsed.setText(error.getMessage()==null?"Could not load recording":error.getMessage());}});}
   finally{if(connection!=null)connection.disconnect();if(file!=null)file.delete();}
  });
 }
 void prepare(){try{
  player=new MediaPlayer();player.setDataSource(audio.getAbsolutePath());
  player.setOnPreparedListener(p->{if(closed)return;loading=false;prepared=true;seek.setMax(p.getDuration());seek.setEnabled(true);play.setEnabled(true);play.setText("▶  Play recording");if(a.hasWindowFocus()){play.setText("Ⅱ  Pause recording");p.start();tick();}else updateTime();});
  player.setOnCompletionListener(p->{play.setText("↻  Replay recording");seek.setProgress(p.getDuration());updateTime();});
  player.setOnErrorListener((p,what,extra)->{handler.removeCallbacks(progress);prepared=false;loading=false;p.release();player=null;seek.setEnabled(false);play.setEnabled(true);play.setText("Retry recording");elapsed.setText("Could not play this recording");return true;});player.prepareAsync();
 }catch(Exception e){if(player!=null){player.release();player=null;}loading=false;play.setEnabled(true);play.setText("Retry recording");}}
 void updateTime(){if(player!=null&&elapsed!=null)elapsed.setText(time(player.getCurrentPosition()/1000)+"  /  "+time(player.getDuration()/1000));}
 final Runnable progress=new Runnable(){public void run(){if(closed||player==null)return;seek.setProgress(player.getCurrentPosition());updateTime();if(player.isPlaying())handler.postDelayed(this,400);}};
 void tick(){handler.removeCallbacks(progress);handler.post(progress);}
 void pause(){if(prepared&&player!=null&&player.isPlaying())player.pause();if(play!=null&&!loading)play.setText("▶  Play recording");handler.removeCallbacks(progress);}
 void close(){closed=true;handler.removeCallbacks(progress);if(player!=null){player.release();player=null;}if(audio!=null)audio.delete();}
}
