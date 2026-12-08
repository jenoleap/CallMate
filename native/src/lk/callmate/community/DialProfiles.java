package lk.callmate.community;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.widget.*;
import org.json.*;

final class DialProfiles {
 private final ModernActivity app;
 private final SharedPreferences store;
 private final JSONArray profiles;
 private final String[] voices={"Aoede","Charon","Kore","Puck","Fenrir"};
 DialProfiles(ModernActivity activity){
  app=activity;
  store=app.getSharedPreferences("dial_profiles_"+app.prefs.getString("pair_device","")+"_"+app.prefs.getString("url","").hashCode()+"_"+app.readToken().hashCode(),0);
  JSONArray saved;
  try{saved=new JSONArray(store.getString("list","[]"));}catch(JSONException e){saved=new JSONArray();}
  profiles=saved;
  if(profiles.length()==0){profiles.put(profile("Personal","Aoede"));profiles.put(profile("Business","Charon"));}
 }
 private JSONObject profile(String name,String voice){
  JSONObject p=new JSONObject();try{p.put("name",name);p.put("voice",voice);}catch(JSONException e){throw new IllegalStateException(e);}return p;
 }
 JSONObject selected(){return profiles.optJSONObject(store.getInt("selected",-1));}
 String label(){JSONObject p=selected();return p==null?"Default assistant":p.optString("name")+" · "+p.optString("voice");}
 private void save(int index){store.edit().putString("list",profiles.toString()).putInt("selected",index).apply();app.show("home");}
 void choose(){
  LinearLayout panel=app.u.col();int pad=app.dp(16);panel.setPadding(pad,pad,pad,pad);
  ScrollView scroll=new ScrollView(app);scroll.addView(panel);
  AlertDialog dialog=new AlertDialog.Builder(app).setTitle("Assistant profiles").setView(scroll).setNegativeButton("Close",null).create();
  int current=store.getInt("selected",-1);
  for(int i=-1;i<profiles.length();i++){
   final int id=i;JSONObject p=profiles.optJSONObject(i);
   String name=p==null?"Default assistant":p.optString("name")+" · "+p.optString("voice");
   boolean active=id==current;
   panel.addView(ContactPicker.chip(app,(active?"✓  ":"")+name,active,()->{dialog.dismiss();save(id);}));
   app.u.gap(panel,7);
  }
  panel.addView(ContactPicker.chip(app,"＋ Create profile",false,()->{dialog.dismiss();edit(-1);}));
  if(selected()!=null)app.u.link(panel,"Edit selected profile",()->{dialog.dismiss();edit(current);});
  dialog.show();dialog.getWindow().setBackgroundDrawable(app.u.bg(Ui.PAPER,24));
 }
 private void edit(int index){
  JSONObject old=profiles.optJSONObject(index);
  LinearLayout form=app.u.col();int pad=app.dp(20);form.setPadding(pad,0,pad,pad);
  EditText name=app.u.input(form,"Profile name","e.g. Personal",old==null?"":old.optString("name"),1);
  name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
  form.addView(app.u.text("Voice",14,Ui.SUB,true));
  Spinner voice=new Spinner(app);
  voice.setAdapter(new ArrayAdapter<String>(app,android.R.layout.simple_spinner_dropdown_item,voices));
  if(old!=null)voice.setSelection(Math.max(0,java.util.Arrays.asList(voices).indexOf(old.optString("voice"))));
  form.addView(voice);
  AlertDialog dialog=new AlertDialog.Builder(app).setTitle(index<0?"Create profile":"Edit profile").setView(form).setPositiveButton("Save",null).setNegativeButton("Cancel",null).create();
  dialog.show();dialog.getButton(-1).setOnClickListener(v->{
   String title=name.getText().toString().trim();
   if(title.isEmpty()){name.setError("Enter a profile name");return;}
   int dest=index<0?profiles.length():index;
   try{profiles.put(dest,profile(title,voice.getSelectedItem().toString()));}catch(JSONException e){return;}
   dialog.dismiss();save(dest);
  });
 }
}
