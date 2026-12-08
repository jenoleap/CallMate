package lk.callmate.community;

import android.app.*;
import android.speech.RecognizerIntent;
import android.media.MediaPlayer;
import android.media.AudioRecord;
import android.media.AudioFormat;
import android.media.MediaRecorder;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.*;
import java.util.*;
import java.util.concurrent.*;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {
 volatile boolean recording=false; int recordKind=0,pendingRecord=0; AudioRecord recorder; Uri referenceClip, consentClip; EditText speechTarget; MediaPlayer previewPlayer;
 final int BG=0xff0b1220, CARD=0xff162235, TEXT=0xfff0f5ff, MUTED=0xffa8b8ce, GREEN=0xff5fe0b3;
 LinearLayout root, body; android.content.SharedPreferences prefs;
 ExecutorService io=Executors.newSingleThreadExecutor(); String tab="home"; boolean busy=false;
 public void onCreate(Bundle b){super.onCreate(b); prefs=getSharedPreferences("callmate",0); getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);show("home");}
 int dp(int v){return (int)(v*getResources().getDisplayMetrics().density);}
 GradientDrawable shape(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(18));return d;}
 TextView label(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(6),0,dp(6));return t;}
 void title(String s){TextView t=label(s,27,TEXT);t.setTypeface(null,Typeface.BOLD);body.addView(t);}
 void info(String s){body.addView(label(s,15,MUTED));}
 LinearLayout card(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(dp(18),dp(14),dp(18),dp(14));l.setBackground(shape(CARD));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,dp(12),0,dp(8));body.addView(l,p);return l;}
 Button button(LinearLayout p,String s,Runnable action){Button b=new Button(this);b.setText(s);b.setTextColor(BG);b.setAllCaps(false);b.setBackground(shape(GREEN));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(52));lp.setMargins(0,dp(10),0,dp(6));p.addView(b,lp);b.setOnClickListener(v->action.run());return b;}
 EditText field(LinearLayout p,String hint,String value,boolean secret){EditText e=new EditText(this);e.setHint(hint);e.setText(value);e.setTextColor(TEXT);e.setHintTextColor(MUTED);e.setTextSize(16);if(secret)e.setInputType(129);p.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
 void show(String page){tab=page;root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(BG);root.setPadding(dp(20),dp(16),dp(20),dp(12));setContentView(root);
 TextView brand=label("◉  CallMate AI",20,GREEN);brand.setTypeface(null,Typeface.BOLD);root.addView(brand);
 ScrollView scroll=new ScrollView(this);body=new LinearLayout(this);body.setOrientation(1);scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
 LinearLayout nav=new LinearLayout(this);root.addView(nav);String[] names={"Home","Messages","Calls","Setup"};String[] ids={"home","messages","calls","setup"};for(int i=0;i<4;i++){final String id=ids[i];TextView n=label(names[i],13,page.equals(id)?GREEN:MUTED);n.setGravity(17);nav.addView(n,new LinearLayout.LayoutParams(0,dp(52),1));n.setOnClickListener(v->show(id));}
 if(page.equals("voice"))voiceSettings();else if(page.equals("setup"))setup();else if(page.equals("calls"))calls();else if(page.equals("messages"))messages();else home();}
 boolean configured(){return !prefs.getString("url","").isEmpty()&&!prefs.getString("token","").isEmpty();}
 void home(){title("Your calls, handled.");info("ඔබ වෙනුවෙන් කතා කරන AI සහායකයා");LinearLayout c=card();c.addView(label(configured()?"Gemini server saved · check connection":"Setup needed",20,TEXT));c.addView(label("Incoming calls reach AI through your provider number. Configure mobile call forwarding with your carrier.",15,MUTED));button(c,"Check assistant status",()->request("GET","/api/status",null,r->{new AppDialog.Builder(this).setTitle("Assistant status").setMessage(r.toString(2)).setPositiveButton("OK",null).show();}));
 LinearLayout f=card();f.addView(label("1   Connect your server\n2   Forward calls to your AI number\n3   Read messages here",18,TEXT));button(f,"Connect assistant",()->show("setup"));button(f,"My voice & Gemini",()->show("voice"));info("AI service needs internet and paid phone / AI accounts. This app does not intercept SIM audio or enable forwarding by itself.");}
 void setup(){title("Connect your assistant");info("Twilio and Gemini keys stay on your server.");LinearLayout c=card();EditText url=field(c,"https://your-server.example",prefs.getString("url",""),false);url.setInputType(17);EditText token=field(c,"App access token",readToken(),true);button(c,"Save connection",()->{String u=url.getText().toString().trim().replaceAll("/+$","");try{URI parsed=new URI(u);if(!"https".equals(parsed.getScheme())||parsed.getHost()==null||parsed.getUserInfo()!=null||parsed.getQuery()!=null||!parsed.getPath().isEmpty())throw new Exception();if(token.getText().length()<32)throw new Exception();prefs.edit().putString("url",u).putString("token",encrypt(token.getText().toString().trim())).apply();toast("Connection saved");show("home");}catch(Exception ex){toast("Use an HTTPS origin and token of at least 32 characters");}});info("Calls use your provider number, not your SIM caller ID. Enable forwarding in your carrier's call settings. Gemini follows the caller language where supported. Test Sinhala speech quality before enabling forwarding.");}
 void calls(){title("Make a call");info("AI calls on your behalf using your provider number.");LinearLayout c=card();EditText number=field(c,"Number, e.g. +447700900123","",false);number.setInputType(3);EditText goal=field(c,"What should the assistant say or ask?","",false);button(c,"Speak call instructions",()->dictate(goal));button(c,"Call now",()->confirm(number,goal,null));button(c,"Schedule a call",()->{Calendar cal=Calendar.getInstance();new DatePickerDialog(this,(d,y,m,day)->{cal.set(y,m,day);new TimePickerDialog(this,(t,h,min)->{cal.set(Calendar.HOUR_OF_DAY,h);cal.set(Calendar.MINUTE,min);cal.set(Calendar.SECOND,0);cal.set(Calendar.MILLISECOND,0);confirm(number,goal,cal.getTimeInMillis()/1000);},cal.get(Calendar.HOUR_OF_DAY),cal.get(Calendar.MINUTE),true).show();},cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show();});button(c,"Open phone dialer",()->{try{startActivity(new Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",number.getText().toString(),null)));}catch(Exception ex){toast("No phone dialer available");}});button(body,"Refresh scheduled calls",()->request("GET","/api/jobs",null,r->{JSONArray a=r.getJSONArray("jobs");LinearLayout l=card();if(a.length()==0)l.addView(label("No scheduled calls",16,MUTED));for(int i=0;i<a.length();i++){JSONObject j=a.getJSONObject(i);l.addView(label(j.optString("number")+" · "+j.optString("status")+"\n"+new Date(j.optLong("run_at")*1000)+"\n"+j.optString("goal"),15,TEXT));if(j.optString("status").equals("pending")){int id=j.getInt("id");button(l,"Cancel #"+id,()->request("POST","/api/jobs/"+id+"/cancel",new JSONObject(),rr->{toast("Cancelled");show("calls");}));}}}));}
 void submitted(JSONObject result){toast("Call submitted");}
 JSONObject listeningOptions(){return null;}
 JSONObject dialProfile(){return null;}
 void confirm(EditText n,EditText g,Long at){String number=n.getText().toString().trim(),goal=g.getText().toString().trim();if(!number.matches("\\+[1-9][0-9]{7,14}")||goal.length()<3){toast("Enter an international number and a call purpose");return;}if(at!=null&&at<=System.currentTimeMillis()/1000){toast("Choose a future time");return;}JSONObject chosen=dialProfile(),listen=listeningOptions();new AppDialog.Builder(this).setTitle(at==null?"Ready to make this call?":"Schedule this call?").setMessage(number+(chosen==null?"":"\n"+chosen.optString("name")+" · "+chosen.optString("voice"))+"\n\n"+goal+(at==null?"":"\n\n"+new Date(at*1000))+"\n\nThis uses your Twilio and Gemini credits.").setNegativeButton("Cancel",null).setPositiveButton("Confirm",(d,w)->{try{JSONObject j=new JSONObject();if(listen!=null)j.put("listen",listen);if(chosen!=null)j.put("assistant_profile",chosen);j.put("number",number);j.put("goal",goal);if(at!=null)j.put("run_at",at);request("POST",at==null?"/api/calls":"/api/jobs",j,r->{if(at==null)submitted(r);else toast("Call scheduled");});}catch(Exception ex){toast("Could not create request");}}).show();}
 void messages(){title("Messages & transcripts");info("Call messages are stored on your server. Tap Refresh to retrieve them.");button(body,"Refresh messages",()->request("GET","/api/messages",null,r->{show("messages");JSONArray a=r.getJSONArray("messages");if(a.length()==0)info("No call messages yet.");for(int i=0;i<a.length();i++){JSONObject m=a.getJSONObject(i);LinearLayout c=card();c.addView(label(m.optString("number")+" · "+m.optString("status"),18,TEXT));c.addView(label(m.optString("created_at"),12,MUTED));c.addView(label(m.optString("summary"),16,TEXT));button(c,"Read conversation",()->new AppDialog.Builder(this).setTitle("Conversation").setMessage(m.optString("transcript")).setPositiveButton("Close",null).show());String id=m.getString("sid");button(c,"Delete message",()->new AppDialog.Builder(this).setTitle("Delete transcript?").setNegativeButton("Keep",null).setPositiveButton("Delete",(d,w)->request("POST","/api/messages/"+Uri.encode(id)+"/delete",new JSONObject(),rr->{toast("Deleted");show("messages");})).show());}}));}
 interface Result {void done(JSONObject j)throws Exception;}
 String accountOrigin(){return ServiceConfig.ORIGIN;}
 void sessionExpired(){toast("Sign in again to continue.");}
 void request(String method,String path,JSONObject data,Result result){boolean pairing=path.equals("/expo/claim");boolean anonymous=pairing||path.equals("/account/code")||path.equals("/account/verify")||path.equals("/account/google/start")||path.equals("/account/google/exchange");if(!anonymous&&!configured()){toast("Sign in to continue");show("setup");return;}if(busy){toast("Please wait for the current request");return;}busy=true;String base=pairing?ServiceConfig.PAIRING:anonymous?accountOrigin():prefs.getString("url",""),token=anonymous?"":readToken();if(base.isEmpty()){busy=false;toast("Sign-in service is not configured for this build.");return;}toast("Connecting…");io.execute(()->{HttpURLConnection c=null;try{c=(HttpURLConnection)new URL(base+path).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(path.equals("/api/voice/enroll")?100000:60000);c.setRequestMethod(method);if(!anonymous)c.setRequestProperty("Authorization","Bearer "+token);if(data!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");try(OutputStream o=c.getOutputStream()){o.write(data.toString().getBytes(StandardCharsets.UTF_8));}}int code=c.getResponseCode();if(code==401&&!anonymous){runOnUiThread(()->{busy=false;if(!isFinishing()&&!isDestroyed())authorizationExpired();});return;}InputStream input=code<400?c.getInputStream():c.getErrorStream();if(input==null)throw new IOException("HTTP "+code);ByteArrayOutputStream buf=new ByteArrayOutputStream();byte[] chunk=new byte[4096];int count;try(InputStream in=input){while((count=in.read(chunk))!=-1){if(buf.size()+count>2000000)throw new IOException("Response too large");buf.write(chunk,0,count);}}JSONObject j=new JSONObject(buf.toString("UTF-8"));if(code<200||code>=300)throw new ServiceResponseError(j.optString("error",j.optString("detail","HTTP "+code)));runOnUiThread(()->{busy=false;if(isFinishing()||isDestroyed())return;try{result.done(j);}catch(Exception e){toast("Unexpected server response");}});}catch(Exception ex){runOnUiThread(()->{busy=false;if(!isFinishing())requestFailed(path,ex);});}finally{if(c!=null)c.disconnect();}});}
 javax.crypto.SecretKey key()throws Exception{KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);if(!ks.containsAlias("callmate-token")){KeyGenerator kg=KeyGenerator.getInstance("AES","AndroidKeyStore");kg.init(new KeyGenParameterSpec.Builder("callmate-token",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());kg.generateKey();}return (javax.crypto.SecretKey)ks.getKey("callmate-token",null);}
 boolean hasEncryptedAppStorage(){
  android.app.admin.DevicePolicyManager policy=getSystemService(android.app.admin.DevicePolicyManager.class);
  return !isDeviceProtectedStorage() && policy!=null &&
      policy.getStorageEncryptionStatus()==android.app.admin.DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER;
 }
 String encrypt(String value)throws Exception{
  try{
   Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
   cipher.init(Cipher.ENCRYPT_MODE,key());
   return Base64.encodeToString(cipher.getIV(),2)+":"+Base64.encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)),2);
  }catch(java.security.GeneralSecurityException | java.security.ProviderException ex){
   // Private, credential-encrypted Android app storage. Backup is disabled in the manifest.
   if(!hasEncryptedAppStorage())throw ex;
   return "fbe:"+value;
  }
 }
 String readToken(){
  String saved=prefs.getString("token","");
  if(saved.isEmpty())return "";
  if(saved.startsWith("fbe:"))return hasEncryptedAppStorage()?saved.substring(4):"";
  try{
   String[] parts=saved.split(":",2);
   Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
   cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(parts[0],2)));
   return new String(cipher.doFinal(Base64.decode(parts[1],2)),StandardCharsets.UTF_8);
  }catch(Exception ex){return "";}
 }
 void authorizationExpired(){if(prefs.getBoolean("managed",false))sessionExpired();else toast("Connection failed: Access code expired");}
 static final class ServiceResponseError extends IOException {
  ServiceResponseError(String message){super(message);}
 }
 void requestFailed(String path,Exception ex){toast(ex instanceof ServiceResponseError?ex.getMessage():"Connection failed: "+ex.getMessage());}
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}


 void stopRecording(){recording=false;try{if(recorder!=null)recorder.stop();}catch(Exception ignored){}}
 void startRecording(int kind){if(recording)return;if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){pendingRecord=kind;requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},204);return;}
 int min=AudioRecord.getMinBufferSize(24000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);if(min<=0){toast("24000 Hz recording is unavailable. Import a compatible WAV instead.");return;}
 try{final AudioRecord audio=new AudioRecord(MediaRecorder.AudioSource.MIC,24000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,9600));if(audio.getState()!=AudioRecord.STATE_INITIALIZED){audio.release();toast("Microphone could not initialize");return;}recorder=audio;recording=true;recordKind=kind;audio.startRecording();toast("Recording… tap Stop when finished. Maximum 30 seconds.");show("voice");
 new Thread(()->{ByteArrayOutputStream pcm=new ByteArrayOutputStream();byte[] buffer=new byte[4800];String error=null;try{while(recording&&pcm.size()<1440000){int n=audio.read(buffer,0,Math.min(buffer.length,1440000-pcm.size()));if(n<0){if(recording)throw new IOException("Microphone read failed");break;}if(n>0)pcm.write(buffer,0,n);}}catch(Exception e){error=e.getMessage();}finally{recording=false;try{audio.stop();}catch(Exception ignored){}audio.release();recorder=null;}
 final String failure=error;final byte[] bytes=pcm.toByteArray();runOnUiThread(()->{if(isFinishing()||isDestroyed())return;if(failure!=null){toast(failure);return;}int minimum=kind==202?480000:144000;if(bytes.length<minimum){toast(kind==202?"Reference recording must be at least 10 seconds":"Consent recording must be at least 3 seconds");show("voice");return;}try{File file=new File(getCacheDir(),kind==202?"voice-reference.wav":"voice-consent.wav");try(FileOutputStream out=new FileOutputStream(file)){java.nio.ByteBuffer header=java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN);header.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36+bytes.length).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short)1).putShort((short)1).putInt(24000).putInt(48000).putShort((short)2).putShort((short)16).put("data".getBytes(StandardCharsets.US_ASCII)).putInt(bytes.length);out.write(header.array());out.write(bytes);}if(kind==202)referenceClip=Uri.fromFile(file);else consentClip=Uri.fromFile(file);toast("Recording saved in app cache. Review and upload when ready.");show("voice");}catch(Exception e){toast("Could not save recording");}});},"CallMateRecorder").start();
 }catch(Exception e){recording=false;if(recorder!=null){recorder.release();recorder=null;}toast("Microphone unavailable");}}
 public void onRequestPermissionsResult(int request,String[] permissions,int[] results){super.onRequestPermissionsResult(request,permissions,results);if(request==204){if(results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)startRecording(pendingRecord);else toast("Microphone access is off. Import a WAV file or enable the microphone in Android settings.");}}
 protected void onPause(){super.onPause();if(recording)stopRecording();}

 void dictate(EditText target){speechTarget=target;Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);i.putExtra(RecognizerIntent.EXTRA_PROMPT,"Dictate your note. Review the text before sending.");try{startActivityForResult(i,201);}catch(ActivityNotFoundException e){toast("Install or enable a speech recognition app, or type your instructions.");}}
 void selectClip(int code){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("audio/*");i.addCategory(Intent.CATEGORY_OPENABLE);try{startActivityForResult(i,code);}catch(Exception e){toast("No audio file picker available");}}
 void voiceSettings(){title("Your voice, your assistant");info("Gemini 3.8 Live handles conversations. Your own synthetic voice uses Gemini 3.8 Flash TTS and may respond more slowly.");
 LinearLayout c=card();c.addView(label("1  Choose your recordings",20,TEXT));c.addView(label("Two WAV files from the same adult speaker: mono, PCM 16-bit, 24000 Hz. Reference: 10–30 seconds of clean natural speech. Consent: 3–30 seconds.",15,MUTED));
 button(c,recording?"Stop recording":"Record reference (10–30 seconds)",()->{if(recording)stopRecording();else startRecording(202);});button(c,"Record consent statement",()->{if(recording)stopRecording();else startRecording(203);});button(c,referenceClip==null?"Choose reference WAV":"Reference WAV selected ✓",()->selectClip(202));button(c,consentClip==null?"Choose consent WAV":"Consent WAV selected ✓",()->selectClip(203));
 c.addView(label("Read this in the consent recording:",15,GREEN));c.addView(label("I am the owner of this voice and I consent to Google using this voice to create a synthetic voice model.",16,TEXT));
 button(c,"Create my synthetic voice",()->{if(referenceClip==null||consentClip==null){toast("Choose both WAV files first");return;}new AppDialog.Builder(this).setTitle("Create and store your voice with Google?").setMessage("I am the adult owner of this voice and consent to sending both recordings to Google to create and store a synthetic voice profile. Google verifies the spoken consent. This may use paid API credits. The profile can be deleted here. Your original recordings are not kept by the CallMate server.").setNegativeButton("Cancel",null).setPositiveButton("I agree · Upload",(d,w)->uploadVoice()).show();});
 LinearLayout v=card();v.addView(label("2  Preview and select",20,TEXT));button(v,"Check voice status",()->request("GET","/api/voice",null,r->new AppDialog.Builder(this).setTitle("Voice status").setMessage("Registered: "+!r.optString("voice_id").isEmpty()+"\nOwn voice enabled: "+r.optBoolean("enabled")+"\nLive: "+r.optString("live_model")+"\nSpeech: "+r.optString("tts_model")).setPositiveButton("OK",null).show()));
 button(v,"Preview my voice",()->request("POST","/api/voice/preview",new JSONObject(),r->playPreview(r.getString("audio"))));
 button(v,"Use my voice on future calls",()->voiceMode(true));button(v,"Use standard Gemini voice",()->voiceMode(false));
 button(v,"Delete my voice from Google",()->new AppDialog.Builder(this).setTitle("Delete the stored voice profile?").setMessage("Future calls will use the standard Gemini voice. Calls already in progress keep their selected voice until they end.").setNegativeButton("Keep",null).setPositiveButton("Delete",(d,w)->request("POST","/api/voice/delete",new JSONObject(),r->toast("Stored voice deleted"))).show());
 info("The caller hears an AI disclosure before the conversation. To give call instructions by voice, open Calls and tap Speak call instructions. Review the text, number and time before confirming.");}
 String clipBase64(Uri uri)throws Exception{try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Cannot open recording");ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>3000000)throw new IOException("Each WAV must be under 3 MB");out.write(b,0,n);}return Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP);}}
 void uploadVoice(){try{JSONObject data=new JSONObject();data.put("reference",clipBase64(referenceClip));data.put("consent",clipBase64(consentClip));data.put("adult_owner_consent",true);request("POST","/api/voice/enroll",data,r->{referenceClip=null;consentClip=null;new File(getCacheDir(),"voice-reference.wav").delete();new File(getCacheDir(),"voice-consent.wav").delete();toast("Voice created. Preview it, then enable it.");show("voice");});}catch(Exception e){toast("Could not read recordings: "+e.getMessage());}}
 void voiceMode(boolean enabled){try{JSONObject data=new JSONObject();data.put("enabled",enabled);request("POST","/api/voice/enable",data,r->toast(enabled?"Your voice enabled for future calls":"Standard Gemini voice selected"));}catch(Exception e){toast("Could not update voice");}}
 void playPreview(String b64)throws Exception{if(previewPlayer!=null){previewPlayer.release();previewPlayer=null;}File f=new File(getCacheDir(),"voice-preview.wav");try(FileOutputStream out=new FileOutputStream(f)){out.write(Base64.decode(b64,Base64.DEFAULT));}previewPlayer=new MediaPlayer();previewPlayer.setDataSource(f.getAbsolutePath());previewPlayer.setOnCompletionListener(mp->{mp.release();previewPlayer=null;f.delete();});previewPlayer.prepare();previewPlayer.start();}
 protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null)return;if(request==201){ArrayList<String> words=data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);if(speechTarget!=null&&words!=null&&!words.isEmpty()){speechTarget.setText(words.get(0));toast("Review the text before sending");}}else if(request==202||request==203){if(request==202)referenceClip=data.getData();else consentClip=data.getData();show("voice");}}

 protected void onDestroy(){stopRecording();super.onDestroy();io.shutdown();if(previewPlayer!=null)previewPlayer.release();new File(getCacheDir(),"voice-preview.wav").delete();new File(getCacheDir(),"voice-reference.wav").delete();new File(getCacheDir(),"voice-consent.wav").delete();}
}
