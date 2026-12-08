package lk.callmate.community;

import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.*;
import android.widget.*;

final class PrismCallForm {
 static final int BASE=Ui.BG, PANEL=Ui.PAPER, WHITE=Ui.INK, SOFT=Ui.SUB;
 private final ModernActivity a;
 private final Ui u;

 PrismCallForm(ModernActivity activity){a=activity;u=a.u;}

 private TextView action(String label, Runnable run){
  TextView t=u.text(label,14,WHITE,true);
  t.setGravity(Gravity.CENTER);
  t.setMinHeight(u.d(48));
  t.setPadding(u.d(8),0,u.d(8),0);
  t.setFocusable(true);
  t.setOnClickListener(v->run.run());
  android.util.TypedValue ripple=new android.util.TypedValue();
  a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,ripple,true);
  t.setForeground(a.getDrawable(ripple.resourceId));
  return t;
 }

 private EditText field(String value,String hint,int type,int size){
  EditText e=new EditText(a);
  e.setInputType(type);
  e.setTextSize(size);
  e.setTextColor(WHITE);
  e.setHintTextColor(SOFT);
  e.setBackgroundColor(android.graphics.Color.TRANSPARENT);
  e.setPadding(0,u.d(6),0,u.d(6));
  e.setHint(hint);
  e.setText(value);
  e.setMinHeight(u.d(48));
  return e;
 }

 private void setting(LinearLayout row,String caption,String value,Runnable choose){
  LinearLayout cell=u.col();
  cell.setBackground(u.bg(PANEL,14));
  cell.setPadding(u.d(13),u.d(9),u.d(10),u.d(9));
  cell.addView(u.text(caption+"  ⌄",12,SOFT,false));
  u.gap(cell,3);
  TextView selection=u.text(value,15,WHITE,true);
  selection.setMaxLines(2);
  selection.setEllipsize(android.text.TextUtils.TruncateAt.END);
  cell.addView(selection);
  cell.setMinimumHeight(u.d(54));
  cell.setFocusable(true);
  cell.setContentDescription(caption+": "+value);
  cell.setOnClickListener(v->choose.run());
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
  if(row.getChildCount()>0)lp.leftMargin=u.d(8);
  row.addView(cell,lp);
 }

 void dialPad(){
  LinearLayout page=a.body;
  LinearLayout header=u.row();
  header.addView(u.text("Dial pad",28,WHITE,true),new LinearLayout.LayoutParams(0,-2,1));
  TextView contacts=action("Contacts",()->CallInputs.contacts(a));
  contacts.setTextColor(WHITE);
  header.addView(contacts);
  page.addView(header);u.gap(page,10);
  DialProfiles profiles=new DialProfiles(a);
  LinearLayout settings=u.row();
  setting(settings,"Assistant",profiles.selected()==null?"Default":profiles.selected().optString("name"),profiles::choose);
  ListeningOptions listening=new ListeningOptions(a);
  org.json.JSONObject options=listening.snapshot();
  String language=options.optString("call")+(options.optString("mode").equals("original")?" · Original":" → "+options.optString("target"));
  setting(settings,"Call & listening",language,listening::choose);
  page.addView(settings);u.gap(page,8);
  LinearLayout noteCard=u.col();noteCard.setBackground(u.prismSurface(PANEL,18));
  noteCard.setPadding(u.d(13),u.d(9),u.d(4),0);
  noteCard.addView(u.text("Call instructions",12,SOFT,false));
  LinearLayout brief=u.row();
  a.currentGoal=field(a.draftGoal,"What should the assistant ask?",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE,16);
  a.currentGoal.setMaxLines(2);
  a.currentGoal.setContentDescription("Call instructions");
  brief.addView(a.currentGoal,new LinearLayout.LayoutParams(0,-2,1));
  LinearLayout microphone=u.row();microphone.setGravity(Gravity.CENTER);
  microphone.setContentDescription("Dictate call instructions");microphone.setFocusable(true);
  microphone.addView(u.icon("mic",Ui.TEAL,22));
  microphone.setOnClickListener(v->a.dictate(a.currentGoal));
  brief.addView(microphone,new LinearLayout.LayoutParams(u.d(48),u.d(48)));
  noteCard.addView(brief);page.addView(noteCard);
  LinearLayout livePanel=u.col();
  LinearLayout utilities=u.row();
  TextView liveAction=action("Live calls",()->{
   if(!a.configured()){a.toast("Connect your account in Settings first.");return;}
   if(a.serverState.optBoolean("activation_pending")){
    livePanel.removeAllViews();
    livePanel.addView(u.text("Live listening is available after your calling account is activated.",15,SOFT,false));
    return;
   }
   if(a.liveScreen!=null)a.liveScreen.stop();
   a.liveScreen=new LiveCallScreen(a,livePanel);
   a.liveScreen.refresh();
  });
  liveAction.setTextColor(Ui.TEAL);
  liveAction.setBackground(u.bg(Ui.MINT,22));
  u.gap(page,8);
  utilities.addView(liveAction);
  a.lastCallStatus(utilities);
  page.addView(utilities);
  page.addView(livePanel);
  page.addView(new View(a),new LinearLayout.LayoutParams(1,0,1));
  LinearLayout recipient=u.row();
  a.currentNumber=field(a.draftNumber,"Enter number",InputType.TYPE_CLASS_PHONE,25);
  a.currentNumber.setGravity(Gravity.CENTER);
  recipient.addView(new View(a),new LinearLayout.LayoutParams(u.d(48),1));
  a.currentNumber.setContentDescription("Phone number");
  a.currentNumber.setSingleLine(true);
  a.currentNumber.setShowSoftInputOnFocus(false);
  recipient.addView(a.currentNumber,new LinearLayout.LayoutParams(0,-2,1));
  TextView delete=action("⌫",()->insertDigit(""));
  delete.setContentDescription("Delete digit");
  recipient.addView(delete,new LinearLayout.LayoutParams(u.d(48),-2));
  page.addView(recipient);
  for(String digits:new String[]{"123","456","789","*0#"}){
   LinearLayout row=u.row();
   page.addView(row);
   for(char digit:digits.toCharArray()){
    String key=String.valueOf(digit);
    TextView t=action(key,()->insertDigit(key));
    t.setTextSize(24);
    String[] letters={"＋","","ABC","DEF","GHI","JKL","MNO","PQRS","TUV","WXYZ"};
    if(Character.isDigit(digit)){
     String caption=letters[digit-'0'];
     if(!caption.isEmpty()){
      android.text.SpannableString label=new android.text.SpannableString(key+"  "+caption);
      label.setSpan(new android.text.style.RelativeSizeSpan(0.44f),3,label.length(),0);
      label.setSpan(new android.text.style.ForegroundColorSpan(SOFT),3,label.length(),0);
      t.setText(label);
     }
    }
    t.setContentDescription(key);
    t.setBackground(u.bg(PANEL,14));
    if(digit=='0'){t.setContentDescription("0, hold for plus");t.setOnLongClickListener(v->{insertDigit("+");return true;});}
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
    lp.setMargins(u.d(3),u.d(2),u.d(3),u.d(2));row.addView(t,lp);
   }
  }
  Button dial=u.button(page,"Start call",true,()->a.review(null));
  dial.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22000000),u.bg(Ui.TEAL,28),null));
 }

 private void insertDigit(String digit){
  EditText e=a.currentNumber;
  int first=e.getSelectionStart(),last=e.getSelectionEnd();
  int from=Math.min(first,last),to=Math.max(first,last);
  if(from<0)from=to=e.length();
  if(digit.isEmpty()&&from==to&&from>0)from--;
  e.getText().replace(from,to,digit);
  e.setSelection(from+digit.length());
 }
 void render(){
  LinearLayout page=a.body;
  LinearLayout heading=u.row();
  heading.addView(u.text("New call",30,WHITE,true),new LinearLayout.LayoutParams(0,-2,1));
  if(a.configured())heading.addView(action("Live calls ↗",()->a.show("live")));
  page.addView(heading);
  u.gap(page,14);
  page.addView(u.text("Call to",14,SOFT,true));
  LinearLayout recipient=u.row();
  a.currentNumber=field(a.draftNumber,"+44 7700 900123",InputType.TYPE_CLASS_PHONE,22);
  a.currentNumber.setSingleLine(true);
  a.currentNumber.setContentDescription("Phone number");
  recipient.addView(a.currentNumber,new LinearLayout.LayoutParams(0,-2,1));
  recipient.addView(action("Contacts",()->CallInputs.contacts(a)));
  page.addView(recipient);
  u.gap(page,14);

  LinearLayout editor=u.col();
  editor.setBackground(u.prismSurface(PANEL,20));
  editor.setPadding(u.d(17),u.d(17),u.d(17),u.d(13));
  page.addView(editor);
  editor.addView(u.text("Call instructions",13,SOFT,true));
  a.currentGoal=field(a.draftGoal,"What would you like to say?",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,18);
  a.currentGoal.setContentDescription("Call instructions");
  a.currentGoal.setGravity(Gravity.TOP);
  a.currentGoal.setMinLines(4);
  editor.addView(a.currentGoal);
  LinearLayout tools=u.row();
  editor.addView(tools);
  tool(tools,"Photo",()->CallInputs.file(a,true));
  tool(tools,"Document",()->CallInputs.file(a,false));
  tool(tools,"Speak",()->a.dictate(a.currentGoal));

  u.gap(page,16);
  Button start=u.button(page,"Start call",true,()->a.review(null));
  a.lastCallStatus(page);
  start.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22000000),u.bg(Ui.TEAL,28),null));
  start.setTextColor(BASE);
  page.addView(action("Choose a time instead",()->a.chooseTime()));
  u.gap(page,16);
  page.addView(u.text("Scheduled calls",19,WHITE,true));
  u.gap(page,8);
  a.jobList=u.col();
  page.addView(a.jobList);
  a.renderJobs();
  page.addView(action("Refresh scheduled calls",()->a.loadJobs()));
 }

 private void tool(LinearLayout row,String label,Runnable run){
  TextView t=action(label,run);
  t.setBackground(u.bg(Ui.MINT,10));
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
  if(row.getChildCount()>0)lp.leftMargin=u.d(5);
  row.addView(t,lp);
 }
}
