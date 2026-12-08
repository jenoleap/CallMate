package lk.callmate.community;

import android.app.AlertDialog;
import android.widget.*;
import org.json.*;

final class ListeningOptions {
 private static final String[] MODES={"Original audio","Translate both","Translate recipient only"};
 private static final String[] IDS={"original","both","recipient"};
 private static final String[] LANGS={"Sinhala","English","Korean"};
 private final ModernActivity app;
 ListeningOptions(ModernActivity activity){app=activity;}
 JSONObject snapshot(){
  JSONObject data=new JSONObject();
  try{data.put("call",app.prefs.getString("call_language","Auto"));
      data.put("target",app.prefs.getString("listen_language","Sinhala"));
      data.put("mode",app.prefs.getString("listen_mode","original"));}
  catch(JSONException e){throw new IllegalStateException(e);}
  return data;
 }
 private Spinner select(LinearLayout panel,String label,String[] names,int current){
  panel.addView(app.u.text(label,14,Ui.SUB,true));
  Spinner spinner=new Spinner(app);
  spinner.setContentDescription(label);
  spinner.setAdapter(new ArrayAdapter<String>(app,android.R.layout.simple_spinner_dropdown_item,names));
  spinner.setSelection(Math.max(0,current));panel.addView(spinner,new LinearLayout.LayoutParams(-1,app.dp(48)));
  return spinner;
 }
 String summary(){
  JSONObject data=snapshot();
  int mode=Math.max(0,java.util.Arrays.asList(IDS).indexOf(data.optString("mode")));
  return "Call: "+data.optString("call")+"   ·   "+MODES[mode]+(mode==0?"":" · "+data.optString("target"))+"　⌄";
 }
 void choose(){
  JSONObject data=snapshot();LinearLayout panel=app.u.col();int pad=app.dp(18);panel.setPadding(pad,pad,pad,pad);
  String[] calls={"Auto","Sinhala","English","Korean"};
  Spinner call=select(panel,"Call language",calls,java.util.Arrays.asList(calls).indexOf(data.optString("call")));
  Spinner mode=select(panel,"Listen mode",MODES,java.util.Arrays.asList(IDS).indexOf(data.optString("mode")));
  Spinner target=select(panel,"Listen in",LANGS,java.util.Arrays.asList(LANGS).indexOf(data.optString("target")));
  mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
   public void onNothingSelected(AdapterView<?> parent){}
   public void onItemSelected(AdapterView<?> parent,android.view.View v,int position,long id){target.setEnabled(position!=0);}
  });
  new AlertDialog.Builder(app).setTitle("Call & listening").setView(panel).setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,w)->{
   app.prefs.edit().putString("call_language",(String)call.getSelectedItem()).putString("listen_language",(String)target.getSelectedItem()).putString("listen_mode",IDS[mode.getSelectedItemPosition()]).apply();
   app.show("home");
  }).show();
 }
}
