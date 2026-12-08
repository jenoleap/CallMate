package lk.callmate.community;

import android.app.AlertDialog;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

final class LiveCallScreen {
    final ModernActivity app;
    private final LinearLayout host;
    private volatile int generation;
    private boolean listening;
    private String sid;
    private String dictationSid;
    private boolean resumeAudio;
    private TextView state;
    private android.widget.Button listen;
    private EditText note;

    LiveCallScreen(ModernActivity app) { this(app,app.body); }
    LiveCallScreen(ModernActivity app, LinearLayout host){this.app=app;this.host=host; }

    void refresh() {
        host.removeAllViews();
        host.addView(app.u.text("Live calls",20,Ui.INK,true));
        app.request("GET","/api/live",null,result->{
            if(app.liveScreen!=this)return;
            JSONArray calls=result.getJSONArray("calls");
            if(calls.length()==0) host.addView(app.u.text("No connected calls.",15,Ui.SUB,false));
            if(host!=app.body && calls.length()==1){JSONObject only=calls.getJSONObject(0);open(only.getString("sid"),only.optString("number"));return;}
            for(int i=0;i<calls.length();i++){
                JSONObject call=calls.getJSONObject(i);
                String id=call.getString("sid"), number=call.optString("number");
                app.u.button(host,"Open call · "+number,false,()->open(id,number));
            }
            app.u.link(host,"Refresh",this::refresh);
        });
    }

    private void open(String id,String number) {
        if(!id.matches("CA[0-9a-fA-F]{32}"))return;
        stop();
        sid=id;
        host.removeAllViews();
        host.addView(app.u.text(number,20,Ui.INK,true));
        LinearLayout panel=app.u.card(host,Ui.PAPER);
        state=app.u.text("Listening is off",14,Ui.SUB,false);
        panel.addView(state);
        listen=app.u.button(panel,"Listen live",true,()->{if(listening)stop();else start();});
        note=app.u.input(panel,"Private note to assistant","Information for the next reply","",
                android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
        android.widget.Button mic=app.u.button(panel,"🎙  Speak private instruction",false,this::speakInstruction);
        mic.setContentDescription("Dictate a private instruction for this call");
        app.u.button(panel,"Send private note",true,()->{
            String text=note.getText().toString().trim();
            if(text.isEmpty()){note.setError("Enter a note first");return;}
            app.request("POST","/api/live/"+sid+"/notes",jsonNote(text),r->{
                if(app.liveScreen!=this)return;
                if(note.getText().toString().trim().equals(text))note.setText("");
                app.toast("Queued for the assistant’s next natural reply");
            });
        });
        app.u.button(panel,"Say goodbye & end call",false,()->new AppDialog.Builder(app)
            .setTitle("End this call?").setMessage("The recipient will hear a short goodbye before the call ends.")
            .setNegativeButton("Keep talking",null).setPositiveButton("End call",(d,w)->
                app.request("POST","/api/live/"+id+"/end",new JSONObject(),r->{
                    if(app.liveScreen!=this)return;
                    stop();host.removeAllViews();
                    host.addView(app.u.text("Ending call · goodbye requested",16,Ui.INK,true));
                    app.u.link(host,"Refresh live calls",this::refresh);
                })).show());
        app.u.link(panel,"All live calls",()->{stop();refresh();});
        if(host!=app.body){panel.post(()->panel.requestRectangleOnScreen(new android.graphics.Rect(0,0,panel.getWidth(),listen.getBottom()),false));start();}
    }

    private void speakInstruction(){
        android.content.Intent intent=new android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT,"Speak a private instruction to send to the assistant");
        dictationSid=sid;
        resumeAudio=listening;
        stop();
        try{app.startActivityForResult(intent,318);}
        catch(android.content.ActivityNotFoundException e){dictationResult(null);app.toast("Voice input unavailable. Type a private note instead.");}
    }

    void dictationResult(android.content.Intent data){
        String target=dictationSid;
        dictationSid=null;
        if(target==null||!target.equals(sid)||app.liveScreen!=this)return;
        if(resumeAudio){resumeAudio=false;start();}
        java.util.ArrayList<String> words=data==null?null:data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
        if(words==null||words.isEmpty())return;
        String text=words.get(0).trim();
        if(text.isEmpty())return;
        if(text.length()>500||app.busy){note.setText(text);app.toast("Review and send the private note.");return;}
        app.request("POST","/api/live/"+target+"/notes",jsonNote(text),r->app.toast("Private instruction sent"));
    }

    private static JSONObject jsonNote(String text){
        JSONObject body=new JSONObject();
        try{body.put("text",text);}catch(org.json.JSONException impossible){throw new IllegalArgumentException(impossible);}
        return body;
    }

    void stop(){
        generation++;
        listening=false;
        if(listen!=null){listen.setText("Listen live");state.setText("Listening is off");}
    }

    private void start(){
        final String url=app.prefs.getString("url","")+"/api/live/"+sid+"/audio";
        final String token=app.readToken();
        final int run=++generation;
        listening=true;listen.setText("Stop listening");state.setText("Connecting audio…");
        new Thread(()->{
            HttpURLConnection conn=null;
            AudioTrack track=null;
            String end="Call audio ended";
            try{
                conn=(HttpURLConnection)new URL(url).openConnection();
                conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(8000);conn.setReadTimeout(25000);
                conn.setRequestProperty("Authorization","Bearer "+token);
                if(conn.getResponseCode()!=200)throw new java.io.IOException();
                int size=AudioTrack.getMinBufferSize(8000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
                track=new AudioTrack(AudioManager.STREAM_MUSIC,8000,AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,Math.max(size,3200),AudioTrack.MODE_STREAM);
                if(generation!=run)return;
                track.play();
                app.runOnUiThread(()->{if(generation==run)state.setText("Listening · microphone off");});
                try(InputStream in=conn.getInputStream()){
                    byte[] buffer=new byte[4097];int carry=0,n;
                    while(generation==run && (n=in.read(buffer,carry,4096))!=-1){
                        if(generation!=run)break;
                        int count=n+carry, even=count & ~1;
                        if(even>0 && track.write(buffer,0,even)<0)throw new java.io.IOException();
                        carry=count-even;
                        if(carry!=0)buffer[0]=buffer[even];
                    }
                }
            }catch(Exception e){end="Audio unavailable. Refresh live calls or try listening again.";}
            finally{
                if(track!=null){try{track.pause();track.flush();}catch(IllegalStateException ignored){}track.release();}
                if(conn!=null)conn.disconnect();
                final String message=end;
                app.runOnUiThread(()->{if(generation==run){stop();state.setText(message);}});
            }
        },"CallMate-listener").start();
    }
}
