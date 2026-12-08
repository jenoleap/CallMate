package lk.callmate.community;

import android.app.*;
import android.os.Bundle;
import android.content.*;
import android.net.Uri;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

/** Presentation layer for the native call, voice and enrollment flows. */
public class ModernActivity extends MainActivity {
 LiveCallScreen liveScreen;
 HistoryScreen history; JSONObject selectedCall=new JSONObject();
 JSONObject assistantState=new JSONObject(); PopupWindow notice;
 Ui u; ProgressBar spinner; JSONObject serverState=new JSONObject(),voiceState=new JSONObject();
 JSONArray messageData=new JSONArray(),jobData=new JSONArray();
 LinearLayout messageList,jobList; String inlineError="",draftNumber="",draftGoal="";
 final android.os.Handler reconnectHandler=new android.os.Handler(android.os.Looper.getMainLooper());
 boolean foreground;
 int retrySeconds=2;
 final Runnable retryStatus=()->{if(foreground && configured()){if(busy)scheduleStatusRetry();else refreshStatus();}};
 void scheduleStatusRetry(){
  reconnectHandler.removeCallbacks(retryStatus);
  if(foreground){reconnectHandler.postDelayed(retryStatus,retrySeconds*1000L);retrySeconds=Math.min(60,retrySeconds*2);}
 }
 protected void onResume(){super.onResume();foreground=true;retrySeconds=2;if(!connected)refreshStatus();}
 protected void onPause(){foreground=false;reconnectHandler.removeCallbacks(retryStatus);super.onPause();}
 void requestFailed(String path,Exception ex){
  super.requestFailed(path,ex);
  if(path.equals("/api/status") && (ex instanceof java.net.SocketException || ex instanceof java.net.SocketTimeoutException || ex instanceof java.net.UnknownHostException))scheduleStatusRetry();
 }
 boolean connected=false; String verificationEmail="",googleLinkProof="";
 EditText currentNumber,currentGoal;
 public void onCreate(Bundle b){u=new Ui(this);if(b!=null){googleLinkProof=b.getString("google_link","");verificationEmail=b.getString("verification_email","");draftNumber=b.getString("number","");draftGoal=b.getString("goal","");}super.onCreate(b);getWindow().setStatusBarColor(Ui.BG);getWindow().setNavigationBarColor(Ui.BG);handleGoogleReturn(getIntent());openReminder(getIntent());}
 protected void onSaveInstanceState(Bundle out){capture();out.putString("google_link",googleLinkProof);out.putString("verification_email",verificationEmail);out.putString("number",draftNumber);out.putString("goal",draftGoal);super.onSaveInstanceState(out);}
 void capture(){if(currentNumber!=null){draftNumber=currentNumber.getText().toString();draftGoal=currentGoal.getText().toString();}}
 TextView label(String text,int size,int color){return u.text(text,size,color==TEXT?Ui.INK:color==MUTED?Ui.SUB:color==GREEN?Ui.TEAL:color,false);}
 void title(String s){body.addView(u.text(s,30,Ui.INK,true));u.gap(body,10);}
 void info(String s){body.addView(u.text(s,14,Ui.SUB,false));u.gap(body,15);}
 LinearLayout card(){return u.card(body,Ui.PAPER);}
 Button button(LinearLayout p,String s,Runnable r){return u.button(p,s,s.matches("(?i).*(call now|save|create|finish|connect|record reference|upload).*"),r);}
 EditText field(LinearLayout p,String hint,String value,boolean secret){return u.input(p,hint,"",value,secret?129:InputType.TYPE_CLASS_TEXT);}
 void heading(String eyebrow,String title,String sub){TextView e=u.text(eyebrow.toUpperCase(Locale.ROOT),11,Ui.TEAL,true);e.setLetterSpacing(.13f);body.addView(e);u.gap(body,10);title(title);info(sub);u.gap(body,10);}
 void show(String page){if(liveScreen!=null){liveScreen.stop();liveScreen=null;}if(history!=null){history.close();history=null;}capture();currentNumber=null;currentGoal=null;tab=page;
  boolean prism=true;
  int surface=prism?PrismCallForm.BASE:Ui.BG;
  View decor=getWindow().getDecorView();
  int lightBars=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
  decor.setSystemUiVisibility(prism?decor.getSystemUiVisibility()&~lightBars:decor.getSystemUiVisibility()|lightBars);
  getWindow().setStatusBarColor(surface);getWindow().setNavigationBarColor(surface);
  root=u.col();root.setBackgroundColor(surface);setContentView(root);root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(0,i.getSystemWindowInsetTop(),0,i.getSystemWindowInsetBottom());return i;});root.requestApplyInsets();
  LinearLayout bar=u.row();bar.setPadding(dp(24),dp(16),dp(24),dp(12));LinearLayout mark=u.row();mark.setGravity(Gravity.CENTER);mark.setBackground(u.bg(Ui.PAPER,12));mark.addView(u.icon("phone",Ui.INK,19));bar.addView(mark,new LinearLayout.LayoutParams(dp(35),dp(35)));TextView brand=u.text("callmate",22,prism?PrismCallForm.WHITE:Ui.INK,true);LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,-2,1);bp.leftMargin=dp(10);bar.addView(brand,bp);TextView state=u.text(connected?"Connected":configured()?"Check connection":"Set up",11,prism?(connected?0xff9be6b6:PrismCallForm.SOFT):connected?Ui.TEAL:Ui.SUB,true);state.setPadding(dp(8),dp(10),dp(8),dp(10));state.setFocusable(true);state.setOnClickListener(v->show("setup"));bar.addView(state);spinner=new ProgressBar(this);bar.addView(spinner,new LinearLayout.LayoutParams(dp(21),dp(21)));spinner.setVisibility(busy?View.VISIBLE:View.INVISIBLE);root.addView(bar);
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);body=u.col();body.setPadding(dp(24),dp(18),dp(24),dp(16));scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  if(!inlineError.isEmpty()){LinearLayout error=u.card(body,0xff45292a);error.addView(u.text(inlineError,14,Ui.RED,false));if(configured())u.button(error,"Retry connection",true,()->refreshStatus());u.link(error,"Dismiss",()->{inlineError="";show(tab);});}
  if(!configured()&&(!accountOrigin().isEmpty()||page.equals("setup"))){accountForm();return;}if(serverState.optBoolean("caller_id_required")&&!page.equals("setup")){callerVerification();return;}if(!configured()&&!page.equals("home")&&(!ServiceConfig.PAIRING.isEmpty()||!page.equals("calls"))){accountForm();return;}if(page.equals("live")){liveScreen=new LiveCallScreen(this);liveScreen.refresh();}else if(page.equals("detail")){history=new HistoryScreen(this);history.render(selectedCall);}else if(serverState.optBoolean("activation_pending")&&(page.equals("messages")||page.equals("voice"))){title(page.equals("calls")?"Calls":page.equals("voice")?"Voice":"Inbox");empty(body,"clock","Awaiting activation",serverState.optString("readiness_message"));}else if(page.equals("calls"))calls();else if(page.equals("messages"))messages();else if(page.equals("setup"))setup();else if(page.equals("voice"))voiceSettings();else home();
  LinearLayout nav=u.row();nav.setGravity(Gravity.CENTER);nav.setPadding(dp(5),dp(5),dp(5),dp(5));nav.setBackground(prism?u.bg(PrismCallForm.PANEL,16):u.border(Ui.PAPER));
  String[] ids={"home","calls","messages","setup"},names={"Dial pad","Calls","Inbox","Settings"},icons={"home","phone","inbox","settings"};
  for(int i=0;i<4;i++){
   final String dest=ids[i];boolean selected=page.equals(dest)||(page.equals("detail")&&dest.equals("messages"))||(page.equals("voice")&&dest.equals("setup"));
   LinearLayout item=u.col();item.setGravity(Gravity.CENTER);item.setPadding(dp(2),dp(10),dp(2),dp(10));item.setMinimumHeight(dp(64));if(selected)item.setBackground(u.bg(Ui.MINT,16));
   View icon=u.icon(icons[i],prism?(selected?PrismCallForm.WHITE:PrismCallForm.SOFT):selected?Ui.TEAL:Ui.SUB,22);LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(22),dp(22));ip.gravity=Gravity.CENTER_HORIZONTAL;item.addView(icon,ip);u.gap(item,6);
   TextView label=u.text(names[i],12,prism?(selected?PrismCallForm.WHITE:PrismCallForm.SOFT):selected?Ui.TEAL:Ui.SUB,selected);label.setGravity(Gravity.CENTER);label.setSingleLine(true);label.setAutoSizeTextTypeUniformWithConfiguration(10,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);item.addView(label,new LinearLayout.LayoutParams(-1,dp(19)));
   nav.addView(item,new LinearLayout.LayoutParams(0,-2,1));item.setSelected(selected);item.setFocusable(true);item.setContentDescription(names[i]+(selected?", selected":""));item.setOnClickListener(v->{if(dest.equals(tab))return;inlineError="";show(dest);if(dest.equals("messages"))loadMessages();else if(dest.equals("calls"))loadJobs();});
  }
  LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.setMargins(dp(16),dp(8),dp(16),dp(12));root.addView(nav,np);
 }
 String number(){return serverState.optString("inbound_number", serverState.optString("provider_number","")).trim();}
 String pretty(String n){return n;}
 boolean ready(){return connected&&serverState.optBoolean("ready_for_calls");}
 boolean configured(){return prefs!=null&&!prefs.getString("url","").isEmpty()&&!readToken().isEmpty();}
 void home(){if(!configured()&&!verificationEmail.isEmpty()){accountForm();return;}new PrismCallForm(this).dialPad();}
 void tile(LinearLayout r,String icon,String title,String sub,Runnable action){LinearLayout p=u.col();p.setBackground(u.bg(Ui.PAPER,22));p.setPadding(dp(17),dp(20),dp(12),dp(20));p.addView(u.icon(icon,Ui.TEAL,25));u.gap(p,17);p.addView(u.text(title,17,Ui.INK,true));u.gap(p,6);p.addView(u.text(sub,12,Ui.SUB,false));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);if(r.getChildCount()>0)lp.leftMargin=dp(12);r.addView(p,lp);p.setOnClickListener(v->action.run());p.setContentDescription(title);}
 void feature(String icon,String title,String sub){LinearLayout r=u.row();r.setPadding(0,0,0,dp(20));LinearLayout spot=u.row();spot.setGravity(Gravity.CENTER);spot.setBackground(u.bg(Ui.MINT,14));spot.addView(u.icon(icon,Ui.TEAL,21));r.addView(spot,new LinearLayout.LayoutParams(dp(43),dp(43)));LinearLayout t=u.col();t.setPadding(dp(14),0,0,0);t.addView(u.text(title,15,Ui.INK,true));u.gap(t,5);t.addView(u.text(sub,13,Ui.SUB,false));r.addView(t,new LinearLayout.LayoutParams(0,-2,1));body.addView(r);}
 void calls(){new PrismCallForm(this).render();}
 String latestSubmitted="";
 void submitted(JSONObject result){
  latestSubmitted=result.optString("sid");
  if(tab.equals("home")||tab.equals("calls"))show(tab);
  toast("Call submitted. Check call status for the outcome.");
 }
 void lastCallStatus(LinearLayout page){
  final String id=latestSubmitted;
  if(!id.matches("CA[0-9a-fA-F]{32}"))return;
  u.link(page,"Check last call status",()->request("GET","/api/live/"+id+"/state",null,r->{
   String status=r.optString("status","unknown").replace('-',' ');
   showNotice("Last call: "+status);
  }));
 }
 JSONObject listeningOptions(){return new ListeningOptions(this).snapshot();}
 JSONObject dialProfile(){return new DialProfiles(this).selected();}
 void review(Long at){capture();if(serverState.optBoolean("activation_pending")){toast("Your calling account is awaiting activation.");return;}if(!configured()){toast("Connect your account in Settings before placing a call.");return;}if(dialProfile()!=null&&!serverState.optBoolean("per_call_profiles")){toast("This server needs the profile update. Select Default assistant to use its existing voice.");return;}if(draftGoal.trim().length()>500){currentGoal.setError("Shorten the instructions to 500 characters.");return;}currentNumber.setText(draftNumber.replaceAll("[\\s()-]",""));confirm(currentNumber,currentGoal,at);}
 void chooseTime(){pickTime(at->review(at/1000));}
 void pickTime(java.util.function.LongConsumer selected){Calendar cal=Calendar.getInstance();new DatePickerDialog(this,(d,y,m,day)->{cal.set(y,m,day);new TimePickerDialog(this,(t,h,min)->{cal.set(Calendar.HOUR_OF_DAY,h);cal.set(Calendar.MINUTE,min);cal.set(Calendar.SECOND,0);cal.set(Calendar.MILLISECOND,0);long at=cal.getTimeInMillis();if(at<=System.currentTimeMillis()){toast("Choose a future time");return;}selected.accept(at);},cal.get(Calendar.HOUR_OF_DAY),cal.get(Calendar.MINUTE),true).show();},cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show();}
 String date(long ms){return java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT).format(new Date(ms));}
 void loadJobs(){if(configured()&&!serverState.optBoolean("activation_pending"))request("GET","/api/jobs",null,r->{jobData=r.optJSONArray("jobs");if(jobData==null)jobData=new JSONArray();if(tab.equals("calls"))renderJobs();});}
 void renderJobs(){if(jobList==null)return;jobList.removeAllViews();if(!configured()){empty(jobList,"clock","Connect to see scheduled calls","Open Settings and connect your assistant.");return;}if(jobData.length()==0){empty(jobList,"clock","Nothing scheduled","Your upcoming calls will appear here.");return;}for(int i=0;i<jobData.length();i++){JSONObject j=jobData.optJSONObject(i);if(j==null)continue;LinearLayout c=u.card(jobList,Ui.PAPER);c.addView(u.text(date(j.optLong("run_at")*1000),12,Ui.SUB,false));u.gap(c,8);c.addView(u.text(j.optString("number"),18,Ui.INK,true));u.gap(c,10);c.addView(u.text(j.optString("goal"),14,Ui.SUB,false));u.gap(c,12);c.addView(u.pill(j.optString("status").replace('_',' '),j.optString("status").equals("submitted")),new LinearLayout.LayoutParams(-2,-2));if(j.optString("status").equals("pending")){int id=j.optInt("id");u.link(c,"Cancel call",()->new AppDialog.Builder(this).setTitle("Cancel this scheduled call?").setNegativeButton("Keep",null).setPositiveButton("Cancel call",(d,w)->request("POST","/api/jobs/"+id+"/cancel",new JSONObject(),r->loadJobs())).show());}}}
 void messages(){title("Inbox");messageList=u.col();body.addView(messageList);renderMessages();u.link(body,"Refresh inbox",()->loadMessages());}
 void loadMessages(){if(configured()&&!serverState.optBoolean("activation_pending"))request("GET","/api/messages",null,r->{messageData=r.optJSONArray("messages");if(messageData==null)messageData=new JSONArray();if(tab.equals("messages"))renderMessages();});}
 void renderMessages(){if(messageList==null)return;messageList.removeAllViews();if(!configured()){empty(messageList,"inbox","Connect to see your inbox","Open Settings and connect your assistant.");return;}if(messageData.length()==0){empty(messageList,"inbox","A little quiet here","When your assistant takes a call, its summary will be waiting here.");return;}for(int i=0;i<messageData.length();i++){JSONObject m=messageData.optJSONObject(i);if(m==null)continue;LinearLayout c=u.card(messageList,Ui.PAPER);c.addView(u.text(pretty(m.optString("number","Unknown caller")),18,Ui.INK,true));u.gap(c,8);c.addView(u.text(m.optString("created_at").replace('T',' '),12,Ui.SUB,false));u.gap(c,15);c.addView(u.text(m.optString("summary").isEmpty()?"Your call summary is being prepared.":m.optString("summary"),15,Ui.INK,false));u.gap(c,12);c.addView(u.pill(m.optString("status"),m.optString("status").equals("completed")),new LinearLayout.LayoutParams(-2,-2));u.link(c,"Details & follow-up",()->conversation(m));}}
 void conversation(JSONObject m){selectedCall=m;show("detail");refreshConversation();}
 void refreshConversation(){String sid=selectedCall.optString("sid");request("GET","/api/messages/"+Uri.encode(sid),null,r->{if(tab.equals("detail")&&selectedCall.optString("sid").equals(sid)){selectedCall=r;show("detail");}});}
 public void onBackPressed(){if(tab.equals("detail")){show("messages");loadMessages();}else if(tab.equals("voice"))show("setup");else if(!tab.equals("home"))show("home");else super.onBackPressed();}
 protected void onStop(){if(liveScreen!=null)liveScreen.stop();if(history!=null)history.pause();super.onStop();}
 protected void onDestroy(){if(liveScreen!=null)liveScreen.stop();if(notice!=null)notice.dismiss();if(history!=null)history.close();super.onDestroy();}

 void empty(LinearLayout parent,String icon,String title,String sub){LinearLayout c=u.card(parent,Ui.PAPER);c.setGravity(Gravity.CENTER);u.gap(c,12);c.addView(u.icon(icon,Ui.SUB,34));u.gap(c,19);c.addView(u.text(title,18,Ui.INK,true));u.gap(c,10);TextView t=u.text(sub,14,Ui.SUB,false);t.setGravity(Gravity.CENTER);c.addView(t);u.gap(c,12);}
 void finishAccountSignIn(String email,JSONObject response)throws Exception{
  prefs.edit().putString("url",accountOrigin()).putString("token",encrypt(response.getString("token"))).putBoolean("managed",true).putString("email",email).apply();
  clearGoogleAttempt();verificationEmail="";googleLinkProof="";inlineError="";show("home");refreshStatus();
 }
 String googleRandom(){
  byte[] bytes=new byte[32];new java.security.SecureRandom().nextBytes(bytes);
  return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
 }
 void clearGoogleAttempt(){prefs.edit().remove("google_state").remove("google_verifier").remove("google_until").apply();}
 void startGoogle(){
  if(busy)return;
  try{
   String verifier=googleRandom(),state=googleRandom();
   byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
   String challenge=Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
   request("POST","/account/google/start",new JSONObject().put("state",state).put("challenge",challenge),r->{
    Uri url=Uri.parse(r.getString("url"));
    if(!"https".equals(url.getScheme())||!"accounts.google.com".equals(url.getAuthority()))throw new IOException();
    prefs.edit().putString("google_state",state).putString("google_verifier",verifier).putLong("google_until",System.currentTimeMillis()+600000).apply();
    try{startActivity(new Intent(Intent.ACTION_VIEW,url));}
    catch(ActivityNotFoundException e){clearGoogleAttempt();toast("Open a browser to sign in with Google.");}
   });
  }catch(Exception e){toast("Could not start Google sign-in.");}
 }
 protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);handleGoogleReturn(intent);openReminder(intent);}
 void openReminder(Intent intent){
  if(intent==null||!ReminderService.OPEN.equals(intent.getAction()))return;
  intent.setAction(null);
  String sid=intent.getStringExtra("sid");
  if(!configured()||sid==null||!sid.matches("CA[0-9a-fA-F]{32}")||!ReminderService.owner(this).equals(intent.getStringExtra("owner")))return;
  request("GET","/api/messages/"+sid,null,r->{selectedCall=r;show("detail");});
 }
 void handleGoogleReturn(Intent intent){
  Uri uri=intent==null?null:intent.getData();
  if(uri==null||!"lk.callmate.community".equals(uri.getScheme())||!"google".equals(uri.getAuthority())||!"/return".equals(uri.getPath()))return;
  intent.setData(null);
  if(configured())return;
  String state=prefs.getString("google_state","");
  if(state.isEmpty()||!state.equals(uri.getQueryParameter("state")))return;
  String verifier=prefs.getString("google_verifier","");
  boolean expired=System.currentTimeMillis()>prefs.getLong("google_until",0);
  clearGoogleAttempt();
  String code=uri.getQueryParameter("code");
  if(expired||code==null||code.isEmpty()){toast(expired?"Google sign-in expired. Try again.":"Google sign-in cancelled.");return;}
  try{
   request("POST","/account/google/exchange",new JSONObject().put("verifier",verifier).put("code",code),r->{
    String email=r.getString("email");
    if(r.has("link_proof")){googleLinkProof=r.getString("link_proof");verificationEmail=email;inlineError="";show("home");}
    else finishAccountSignIn(email,r);
   });
  }catch(JSONException e){toast("Could not finish Google sign-in.");}
 }
 String verificationDigits="";
 void callerVerification(){
  title("Verify your caller ID");
  LinearLayout c=card();
  c.addView(u.text("Enter your own phone number, including its country code. When it rings, enter the six digits shown here using your phone keypad.",16,Ui.INK,false));
  EditText phone=u.input(c,"Your number","+44…","",InputType.TYPE_CLASS_PHONE);
  u.button(c,"Call me to verify",true,()->{
   String number=phone.getText().toString().replaceAll("[ ()-]","");
   if(!number.matches("[+][1-9][0-9]{7,14}")){phone.setError("Include + and the country code");return;}
   try{request("POST","/account/caller-id",new JSONObject().put("number",number),r->{
    verificationDigits=r.getString("code");show("home");
   });}catch(JSONException e){toast("Could not start verification.");}
  });
  if(!verificationDigits.isEmpty())c.addView(u.text("Verification code  "+verificationDigits,24,Ui.INK,true));
  u.button(c,"I've finished · Check verification",false,()->refreshStatus());
  u.link(c,"Account settings",()->show("setup"));
 }
 void accountForm(){
  title(verificationEmail.isEmpty()?"Welcome to Call Mate":"Check your email");
  LinearLayout c=card();
  if(verificationEmail.isEmpty()){
   if(!ServiceConfig.PAIRING.isEmpty()){
    c.addView(u.text("Activate this phone once. Call Mate remembers it for future calls and app updates.",15,Ui.SUB,false));
    EditText ticket=u.input(c,"Phone activation code","Paste your one-time code","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    u.button(c,"Activate live calls",true,()->{
     String code=ticket.getText().toString().trim();
     if(!code.matches("[A-Za-z0-9_-]{43}")){ticket.setError("Paste the complete activation code");return;}
     String device=prefs.getString("pair_device","");
     if(device.isEmpty()){
      device=UUID.randomUUID().toString().replace("-","");
      prefs.edit().putString("pair_device",device).apply();
     }
     try{
      request("POST","/expo/claim",new JSONObject().put("ticket",code).put("device",device),r->{
       String origin=r.optString("server");
       if(!ServiceConfig.PAIRING.equals(origin)){toast("Unexpected calling service.");return;}
       saveConnection(origin,r.optString("token"));
       if(configured())show("home");
      });
     }catch(JSONException e){toast("Could not activate this phone.");}
    });
   }
   if(accountOrigin().isEmpty() && ServiceConfig.PAIRING.isEmpty()){
    c.addView(u.text("Call Mate Community connects to your own server. Calls use the server operator’s Twilio and Gemini accounts and may incur charges.",15,Ui.SUB,false));
    u.gap(c,14);
    u.button(c,"Import connection file",true,()->pickConnection());
    u.gap(c,10);
    u.section(c,"Or enter your connection");
    EditText url=u.input(c,"Server address","https://your-assistant.example","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
    EditText token=u.input(c,"App access token","From your server operator","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
    token.setSaveEnabled(false);
    u.button(c,"Connect",false,()->saveConnection(url.getText().toString(),token.getText().toString()));
    u.link(c,"Back to dial pad",()->show("home"));
    return;
   }
   if(accountOrigin().isEmpty())return;
   c.addView(u.text("Create an account or sign in to manage calls, messages and your assistant.",16,Ui.INK,false));
   u.button(c,"Continue with Google",true,()->startGoogle());
   EditText email=u.input(c,"Email address","you@example.com","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
   u.button(c,"Continue with email",false,()->{
    String address=email.getText().toString().trim();
    if(!android.util.Patterns.EMAIL_ADDRESS.matcher(address).matches()){email.setError("Enter a valid email address");return;}
    try{request("POST","/account/code",new JSONObject().put("email",address),r->{clearGoogleAttempt();googleLinkProof="";verificationEmail=address;show("home");});}
    catch(JSONException e){toast("Could not request a code.");}
   });
  }else{
   c.addView(u.text("Enter the eight-digit code sent to "+verificationEmail+". It expires in 10 minutes.",15,Ui.INK,false));
   EditText code=u.input(c,"Sign-in code","8 digits","",InputType.TYPE_CLASS_NUMBER);
   u.button(c,"Verify and continue",true,()->{
    String value=code.getText().toString().trim();
    if(!value.matches("[0-9]{8}")){code.setError("Enter the eight-digit code");return;}
    String email=verificationEmail;
    try{request("POST","/account/verify",new JSONObject().put("email",email).put("code",value).put("link_proof",googleLinkProof),r->finishAccountSignIn(email,r));}catch(JSONException e){toast("Could not verify your code.");}
   });
   u.link(c,"Use another email or request a new code",()->{if(!busy){googleLinkProof="";verificationEmail="";show("home");}});
  }
  privacyLink(body);
 }
 void privacyLink(LinearLayout parent){if(!accountOrigin().isEmpty())u.link(parent,"Privacy policy",()->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(accountOrigin()+"/privacy")));}catch(ActivityNotFoundException e){toast("No web browser available.");}});}
 void authorizationExpired(){
  if(!ServiceConfig.PAIRING.isEmpty() && ServiceConfig.PAIRING.equals(prefs.getString("url",""))){
   prefs.edit().remove("token").remove("managed").apply();
   connected=false;serverState=new JSONObject();inlineError="Activate this phone with a new one-time code.";
   reconnectHandler.removeCallbacks(retryStatus);show("setup");
  }else super.authorizationExpired();
 }
 void sessionExpired(){
  prefs.edit().remove("url").remove("token").remove("managed").remove("email").apply();
  new File(getCacheDir(),"voice-reference.wav").delete();
  new File(getCacheDir(),"voice-consent.wav").delete();
  finish();startActivity(new Intent(this,ModernActivity.class));
 }
 void setup(){if(!configured()){accountForm();return;}title("Settings");
  if(prefs.getBoolean("managed",false)){
   LinearLayout c=card();u.section(c,"Account");c.addView(u.text(prefs.getString("email",""),16,Ui.INK,false));
   u.link(c,"Sign out",()->request("POST","/account/logout",new JSONObject(),r->sessionExpired()));
   u.link(c,"Delete account",()->new AppDialog.Builder(this).setTitle("Delete your account?").setMessage("You will be signed out on all devices. Your assistant will be disconnected from your account and its stored data queued for removal.").setNegativeButton("Keep account",null).setPositiveButton("Delete account",(d,w)->request("POST","/account/delete",new JSONObject(),r->sessionExpired())).show());
   privacyLink(c);
   if(serverState.has("assistant"))new AssistantSection(this,assistantState).render(body);
   return;
  }
if(!ServiceConfig.PAIRING.isEmpty() && ServiceConfig.PAIRING.equals(prefs.getString("url",""))){
   LinearLayout status=card();
   status.addView(u.text(connected?"Phone connected":"Phone activated",19,Ui.INK,true));
   u.button(status,"Check connection",false,()->refreshStatus());
   if(serverState.has("assistant"))new AssistantSection(this,assistantState).render(body);
   return;
  }
LinearLayout summary=card();if(!accountOrigin().isEmpty())u.link(summary,"Switch to a Call Mate account",()->new AppDialog.Builder(this).setTitle("Switch to a Call Mate account?").setMessage("This removes the saved connection from this device. Your existing server and its data stay with that server.").setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,w)->sessionExpired()).show());summary.addView(u.pill(ready()?"Connected & ready":"Connection needed",ready()),new LinearLayout.LayoutParams(-2,-2));u.gap(summary,17);summary.addView(u.text("Your assistant connection",19,Ui.INK,true));u.gap(summary,9);summary.addView(u.text(serverState.optString("readiness_message",configured()?"Connection saved. Check it to see what's left.":"Import your connection file, or enter the details supplied with your server."),14,Ui.SUB,false));u.button(summary,"Import connection file",true,()->pickConnection());
  LinearLayout c=card();u.section(c,"Connection details");EditText url=u.input(c,"Server address","https://your-assistant.example",prefs.getString("url",""),17);EditText token=u.input(c,"Private connection code","Your app access token","",129);u.button(c,"Save & check connection",false,()->saveConnection(url.getText().toString(),token.getText().toString()));
  new AssistantSection(this,assistantState).render(body);
  LinearLayout guide=card();u.section(guide,"Before your first call");guide.addView(u.text("1. Connect your server.\n\n2. Add your Gemini key on the server.\n\n3. Test your assistant number.\n\n4. For incoming calls, configure the Twilio voice webhook.",14,Ui.SUB,false));u.gap(guide,20);guide.addView(u.text("CallMate · Android 8+\nYour provider keys stay on your server.",12,Ui.SUB,false));}
 void refreshStatus(){if(configured()&&!busy)request("GET","/api/status",null,r->{connected=true;retrySeconds=2;reconnectHandler.removeCallbacks(retryStatus);inlineError="";serverState=r;if(!r.optBoolean("caller_id_required"))verificationDigits="";JSONObject profile=r.optJSONObject("assistant");if(profile!=null)assistantState=profile;if(tab.equals("home")||tab.equals("setup")||tab.equals("calls"))show(tab);});}
 void saveConnection(String base,String token){try{base=base.trim().replaceAll("/+$","");token=token.trim();URI uri=new URI(base);if(!"https".equals(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null||!uri.getPath().isEmpty()||token.length()<32)throw new Exception();if(busy){toast("Wait for the current request to finish.");return;}connected=false;serverState=new JSONObject();assistantState=new JSONObject();voiceState=new JSONObject();messageData=new JSONArray();jobData=new JSONArray();selectedCall=new JSONObject();prefs.edit().putBoolean("managed",false).putString("url",base).putString("token",encrypt(token)).apply();inlineError="";show("setup");refreshStatus();}catch(Exception e){toast("Use an HTTPS server address and a connection code of at least 32 characters.");}}
 void pickConnection(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("application/json");i.addCategory(Intent.CATEGORY_OPENABLE);try{startActivityForResult(i,205);}catch(Exception e){toast("No file picker available.");}}
 void openVoice(){show("voice");if(configured()&&!busy&&!serverState.optBoolean("activation_pending"))request("GET","/api/voice",null,r->{voiceState=r;if(tab.equals("voice"))show("voice");});}
 void voiceSettings(){heading("Sounds like you","A familiar voice.","Keep the standard Gemini voice, or create\na synthetic voice from your own recordings.");LinearLayout c=card();c.addView(u.pill(voiceState.optBoolean("enabled")?"Your voice selected":"Standard Gemini voice",true),new LinearLayout.LayoutParams(-2,-2));u.gap(c,15);c.addView(u.text("Your assistant's sound",19,Ui.INK,true));u.gap(c,9);c.addView(u.text("Custom voices add a speech step, so replies may take a little longer.",14,Ui.SUB,false));
  if(!voiceState.optString("voice_id").isEmpty()){u.button(c,"Listen to my voice",true,()->request("POST","/api/voice/preview",new JSONObject(),r->playPreview(r.getString("audio"))));u.button(c,voiceState.optBoolean("enabled")?"Use standard voice":"Use my voice",false,()->setVoiceMode(!voiceState.optBoolean("enabled")));u.link(c,"Delete stored voice",()->new AppDialog.Builder(this).setTitle("Delete your stored voice?").setMessage("This removes the profile from Google. New calls will use the standard voice.").setNegativeButton("Keep",null).setPositiveButton("Delete",(d,w)->request("POST","/api/voice/delete",new JSONObject(),r->{voiceState=r;show("voice");})).show());}
  else {LinearLayout ref=card();u.section(ref,"01  Your natural voice");ref.addView(u.text("Speak naturally for 10–30 seconds in a quiet place. Tell a short story or describe your day.",14,Ui.SUB,false));u.button(ref,recording&&recordKind==202?"Stop recording":referenceClip==null?"Record my voice":"Record again",true,()->{if(recording)stopRecording();else startRecording(202);});u.link(ref,referenceClip==null?"Import a WAV file instead":"Reference ready · Import another",()->selectClip(202));LinearLayout consent=card();u.section(consent,"02  Your permission");consent.addView(u.text("Record yourself reading this statement:",14,Ui.SUB,false));u.gap(consent,16);consent.addView(u.text("I am the owner of this voice and I consent to Google using this voice to create a synthetic voice model.",17,Ui.INK,true));u.button(consent,recording&&recordKind==203?"Stop recording":consentClip==null?"Record permission":"Record permission again",false,()->{if(recording)stopRecording();else startRecording(203);});u.link(consent,consentClip==null?"Import consent WAV":"Permission ready · Import another",()->selectClip(203));LinearLayout upload=card();u.section(upload,"Ready when you are");upload.addView(u.text("Both recordings must be from the same adult speaker. Google verifies your spoken consent.",14,Ui.SUB,false));Button b=u.button(upload,"Create my voice",true,()->new AppDialog.Builder(this).setTitle("Create your synthetic voice?").setMessage("I am the adult owner of this voice and agree to send both recordings to Google to create and store a synthetic voice profile. This may use API credits. You can delete it here.").setNegativeButton("Not yet",null).setPositiveButton("I agree · Create",(d,w)->uploadVoice()).show());b.setEnabled(referenceClip!=null&&consentClip!=null&&!recording);b.setAlpha(b.isEnabled()?1:.45f);}
  u.link(body,"Back to settings",()->show("setup"));}
 void setVoiceMode(boolean enabled){try{request("POST","/api/voice/enable",new JSONObject().put("enabled",enabled),r->{voiceState=r;show("voice");});}catch(Exception e){toast("Could not change the voice.");}}
 void uploadVoice(){try{JSONObject data=new JSONObject().put("reference",clipBase64(referenceClip)).put("consent",clipBase64(consentClip)).put("adult_owner_consent",true);request("POST","/api/voice/enroll",data,r->{voiceState=r;referenceClip=null;consentClip=null;new File(getCacheDir(),"voice-reference.wav").delete();new File(getCacheDir(),"voice-consent.wav").delete();show("voice");toast("Your voice is ready to preview.");});}catch(Exception e){toast("Use two 24 kHz mono WAV recordings under 3 MB each.");}}
 public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){super.onRequestPermissionsResult(code,permissions,grants);if(code==312 && history!=null && tab.equals("detail"))history.pickReminder(selectedCall);if(code==311){if(grants.length>0&&grants[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)CallInputs.contacts(this);else CallInputs.systemContacts(this);}}
 protected void onActivityResult(int req,int result,Intent data){if(req==318){if(liveScreen!=null)liveScreen.dictationResult(result==RESULT_OK?data:null);return;}if(CallInputs.result(this,req,result,data))return;if(req!=205){super.onActivityResult(req,result,data);return;}if(result!=RESULT_OK||data==null)return;try{ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=getContentResolver().openInputStream(data.getData())){byte[] bytes=new byte[1024];int n;while((n=in.read(bytes))!=-1){if(out.size()+n>8192)throw new IOException();out.write(bytes,0,n);}}JSONObject j=new JSONObject(out.toString("UTF-8"));saveConnection(j.getString("server"),j.getString("token"));}catch(Exception e){toast("This is not a valid CallMate connection file.");}}
 void request(String method,String path,JSONObject data,Result result){super.request(method,path,data,r->{if(spinner!=null)spinner.setVisibility(View.INVISIBLE);result.done(r);});}
 void toast(String s){if(s.equals("Connecting…")){if(spinner!=null)spinner.setVisibility(View.VISIBLE);return;}if(s.startsWith("Connection failed:")||s.equals("Unexpected server response")){if(spinner!=null)spinner.setVisibility(View.INVISIBLE);connected=false;serverState=new JSONObject();if(!configured()){inlineError=s.contains("Unable to resolve host")?"Cannot reach Call Mate. Check your internet connection and try again.":s;show(tab);return;}inlineError=s.contains("Unable to resolve host")?"Cannot reach your assistant. Check your internet connection and try again.":s;show(tab);return;}showNotice(s);if(s.equals("Call scheduled")&&tab.equals("calls"))loadJobs();}
 void showNotice(String message){if(isFinishing()||isDestroyed()||root==null)return;if(notice!=null)notice.dismiss();LinearLayout panel=u.col();panel.setPadding(dp(20),dp(16),dp(20),dp(16));panel.setBackground(u.bg(Ui.INK,18));TextView text=u.text(message,14,Ui.PAPER,false);panel.addView(text);notice=new PopupWindow(panel,getResources().getDisplayMetrics().widthPixels-dp(40),-2,false);notice.setElevation(dp(10));notice.setTouchable(false);notice.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);notice.showAtLocation(root,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL,0,dp(110));final PopupWindow current=notice;root.postDelayed(()->current.dismiss(),3800);}

}
