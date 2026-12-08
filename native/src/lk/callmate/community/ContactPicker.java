package lk.callmate.community;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.drawable.*;
import android.content.res.ColorStateList;
import android.telephony.PhoneNumberUtils;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

final class ContactPicker {
 final ModernActivity a;
 final Ui u;
 final SharedPreferences pins;
 final List<String> contacts;
 final List<String> visible=new ArrayList<>();
 final LinearLayout panel, favorites;
 final EditText search;
 final BaseAdapter adapter;
 final AlertDialog dialog;

 static TextView chip(ModernActivity a,String text,boolean active,Runnable click){
  int color=active?Ui.TEAL:Ui.MINT;
  TextView t=a.u.text(text,15,active?Ui.BG:Ui.INK,true);
  GradientDrawable shape=a.u.bg(color,26);shape.setStroke(a.dp(1),active?Ui.TEAL:Ui.LINE);
  t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33888899),shape,null));
  t.setGravity(Gravity.CENTER);t.setPadding(a.dp(15),a.dp(8),a.dp(15),a.dp(8));t.setMinHeight(a.dp(48));
  t.setFocusable(true);t.setOnClickListener(v->click.run());return t;
 }

 ContactPicker(ModernActivity app,List<String> rows,boolean access){
  a=app;u=a.u;contacts=rows;
  pins=a.getSharedPreferences("contact_favorites",0);
  panel=u.col();panel.setPadding(a.dp(16),a.dp(16),a.dp(16),a.dp(8));
  LinearLayout heading=u.row();panel.addView(heading);
  heading.addView(u.text("Favorites",18,Ui.INK,true),new LinearLayout.LayoutParams(0,-2,1));
  heading.addView(chip(a,"＋ Add",false,this::addNumber));
  HorizontalScrollView rail=new HorizontalScrollView(a);rail.setHorizontalScrollBarEnabled(false);favorites=u.row();rail.addView(favorites);panel.addView(rail);u.gap(panel,8);
  search=u.input(panel,"Contacts","Search name or number","",1);search.setSingleLine(true);
  panel.setFocusableInTouchMode(true);panel.requestFocus();
  if(!access)u.link(panel,"Show phone contacts",()->{dialogDismiss();a.requestPermissions(new String[]{android.Manifest.permission.READ_CONTACTS},311);});
  ListView list=new ListView(a);list.setDivider(null);panel.addView(list,new LinearLayout.LayoutParams(-1,0,1));
  adapter=new BaseAdapter(){
   public int getCount(){return visible.size();}
   public String getItem(int i){return visible.get(i);}
   public long getItemId(int i){return i;}
   public View getView(int i,View old,ViewGroup parent){
    String row=getItem(i),num=number(row),name=title(row);
    LinearLayout line=u.row();line.setPadding(0,a.dp(3),0,a.dp(3));
    TextView item=chip(a,name.equals(num)?num:name+"\n"+num,false,()->pick(num));item.setGravity(Gravity.CENTER_VERTICAL);
    line.addView(item,new LinearLayout.LayoutParams(0,-2,1));
    String key=PhoneNumberUtils.normalizeNumber(num);boolean pinned=pins.contains(key);
    TextView star=chip(a,pinned?"★":"☆",pinned,()->{if(pinned)pins.edit().remove(key).apply();else pins.edit().putString(key,row).apply();redraw();});
    star.setContentDescription((pinned?"Remove favorite ":"Add favorite ")+name);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.leftMargin=a.dp(6);line.addView(star,lp);return line;
   }
  };list.setAdapter(adapter);
  search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int n){}public void afterTextChanged(Editable e){}public void onTextChanged(CharSequence s,int st,int b,int c){filter();}});
  dialog=new AlertDialog.Builder(a).setView(panel).setNegativeButton("Close",null).create();dialog.show();
  Window w=dialog.getWindow();if(w!=null){w.setBackgroundDrawable(u.bg(Ui.PAPER,24));w.setLayout((int)(a.getResources().getDisplayMetrics().widthPixels*.95),(int)(a.getResources().getDisplayMetrics().heightPixels*.80));}
  redraw();
 }
 void dialogDismiss(){dialog.dismiss();}
 static String number(String row){return row.substring(row.lastIndexOf('\n')+1);}
 static String title(String row){
  int split=row.lastIndexOf('\n');String name=split<0?"":row.substring(0,split);
  return name.isEmpty()||name.matches("[+0-9() .-]+")?number(row):name;
 }
 void pick(String num){CallInputs.selectNumber(a,num);dialog.dismiss();}
 void filter(){
  String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);
  visible.clear();for(String row:contacts)if(row.toLowerCase(Locale.ROOT).contains(q))visible.add(row);
  adapter.notifyDataSetChanged();
 }
 void redraw(){
  favorites.removeAllViews();
  ArrayList<String> saved=new ArrayList<>();for(Object v:pins.getAll().values())if(v instanceof String)saved.add((String)v);Collections.sort(saved,String.CASE_INSENSITIVE_ORDER);
  for(String row:saved){
   TextView pill=chip(a,"★  "+title(row),true,()->pick(number(row)));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.rightMargin=a.dp(6);favorites.addView(pill,lp);
   pill.setOnLongClickListener(v->{new AlertDialog.Builder(a).setMessage("Remove "+title(row)+" from favorites?").setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,i)->{pins.edit().remove(PhoneNumberUtils.normalizeNumber(number(row))).apply();redraw();}).show();return true;});
  }
  if(saved.isEmpty())favorites.addView(u.text("Star a contact or add a number.",14,Ui.SUB,false));
  filter();
 }
 void addNumber(){
  LinearLayout form=u.col();form.setPadding(a.dp(20),0,a.dp(20),0);
  EditText name=u.input(form,"Name (optional)","Name","",1);
  EditText num=u.input(form,"Phone number","+ country code and number",a.currentNumber==null?"":a.currentNumber.getText().toString(),3);
  AlertDialog d=new AlertDialog.Builder(a).setTitle("Add favorite").setView(form).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();d.show();
  d.getButton(-1).setOnClickListener(v->{String n=PhoneNumberUtils.normalizeNumber(num.getText().toString());
   if(!n.matches("\\+?[0-9]{5,15}")){num.setError("Enter a phone number");return;}
   pins.edit().putString(n,name.getText().toString().trim()+"\n"+n).apply();d.dismiss();redraw();});
 }
}
