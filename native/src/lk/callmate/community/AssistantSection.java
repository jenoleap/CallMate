package lk.callmate.community;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** Inline settings section: no extra navigation tab. */
final class AssistantSection {
 final ModernActivity a;final Ui u;final JSONObject value;
 final Map<String,EditText> fields=new LinkedHashMap<>();final Map<String,String> choices=new LinkedHashMap<>();
 AssistantSection(ModernActivity owner,JSONObject profile){a=owner;u=a.u;value=profile;}
 EditText field(LinearLayout p,String key,String title,String hint,int limit,boolean multiline){EditText e=u.input(p,title,hint,value.optString(key),InputType.TYPE_CLASS_TEXT|(multiline?InputType.TYPE_TEXT_FLAG_MULTI_LINE:InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(limit)});if(multiline){e.setMinLines(3);e.setGravity(Gravity.TOP|Gravity.START);}fields.put(key,e);return e;}
 void choice(LinearLayout p,String key,String title,String[] options,String fallback){p.addView(u.text(title,13,Ui.INK,true));String selected=value.optString(key,fallback);choices.put(key,selected);Button pick=u.button(p,selected+"  ▾",false,()->choose(key,title,options,p));pick.setTag(key);u.gap(p,16);}
 void choose(String key,String title,String[] options,LinearLayout parent){
  LinearLayout list=u.col();final android.app.Dialog[] dialog={null};
  for(String option:options)u.button(list,(option.equals(choices.get(key))?"✓  ":"")+option,false,()->{choices.put(key,option);Button pick=parent.findViewWithTag(key);if(pick!=null)pick.setText(option+"  ▾");if(dialog[0]!=null)dialog[0].dismiss();});
  dialog[0]=new AppDialog.Builder(a).setTitle(title).setView(list).setNegativeButton("Cancel",null).show();
 }
 void render(LinearLayout parent){
  LinearLayout c=u.card(parent,Ui.PAPER);u.section(c,"AI assistant");c.addView(u.text("A familiar voice. Your way of speaking.",14,Ui.SUB,false));u.gap(c,8);
  field(c,"assistant_name","Assistant name","Callmate",60,false);field(c,"owner_name","Your name","How your assistant should introduce you",100,false);u.gap(c,20);
  choice(c,"language","Conversation language",new String[]{"Auto","Sinhala","English"},"Auto");
  choice(c,"voice","Standard Gemini voice",new String[]{"Kore","Puck","Charon","Aoede","Fenrir"},"Kore");
  c.addView(u.text("Your enrolled voice takes priority when enabled.",12,Ui.SUB,false));u.link(c,"Manage my own voice",()->a.openVoice());
  choice(c,"tone","Tone",new String[]{"Friendly and natural","Warm and polite","Professional","Friendly and relaxed"},"Friendly and natural");
  choice(c,"style","Speaking style",new String[]{"Adaptive conversation","Natural and concise","Very brief","Detailed when needed"},"Adaptive conversation");
  field(c,"personality","Personality","For example: calm, thoughtful and friendly",1000,true);
  field(c,"instructions","Personal instructions","How should your assistant handle your calls?",4000,true);
  field(c,"about_owner","About you · private context","Facts and preferences your assistant should know",4000,true);
  u.gap(c,12);c.addView(u.text("Private context helps your assistant understand you. It is not an introduction to read to callers. Changes apply to the next call.",12,Ui.SUB,false));
  u.button(c,"Save assistant settings",true,()->{try{JSONObject data=new JSONObject();for(Map.Entry<String,EditText> e:fields.entrySet())data.put(e.getKey(),e.getValue().getText().toString());for(Map.Entry<String,String> e:choices.entrySet())data.put(e.getKey(),e.getValue());a.request("POST","/api/assistant",data,r->{a.assistantState=r;a.toast("Assistant settings saved · applies to new calls");});}catch(Exception e){a.toast("Could not save assistant settings");}});
  LinearLayout calls=u.card(parent,Ui.PAPER);u.section(calls,"Call settings");
  calls.addView(u.text("Set a time budget for your assistant",14,Ui.SUB,false));
  EditText minutes=u.input(calls,"Maximum call duration · minutes","1–30",String.valueOf(value.optInt("max_duration_seconds",300)/60),InputType.TYPE_CLASS_NUMBER);
  minutes.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2)});
  u.gap(calls,15);calls.addView(u.text("Your assistant prioritizes the task and reserves time to confirm the outcome. The call ends at the limit, even if the task is unfinished. Applies to new calls; scheduled calls use the setting when placed.",13,Ui.SUB,false));
  u.button(calls,"Save call duration",true,()->{try{int n=Integer.parseInt(minutes.getText().toString());if(n<1||n>30)throw new IllegalArgumentException();a.request("POST","/api/assistant",new JSONObject().put("max_duration_seconds",n*60),r->{a.assistantState=r;a.toast("Call duration saved · "+n+" minutes");});}catch(Exception e){a.toast("Choose a duration from 1 to 30 minutes");}});
 }
}
