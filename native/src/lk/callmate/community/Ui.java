package lk.callmate.community;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

final class Ui {
 static final int BG=0xff101113, PAPER=0xff1c1e21, INK=0xfff7f7fa, SUB=0xffbec2ca,
  TEAL=0xffeeeef4, MINT=0xff33353c, LINE=0xff454752, RED=0xffffb2a7;
 final Context c;
 Ui(Context context){c=context;}
 LayerDrawable prismSurface(int color,float radius){
  GradientDrawable rim=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
    new int[]{0xffa1b9bd,0xff686c76,0xff9691ff,0xffffd39d,0xff45464e,0xff555960});
  rim.setCornerRadius(d(radius));
  LayerDrawable panel=new LayerDrawable(new Drawable[]{rim,bg(color,radius-1)});
  int inset=Math.max(1,d(1));
  panel.setLayerInset(1,inset,inset,inset,inset);
  return panel;
 }
 int d(float v){return Math.round(v*c.getResources().getDisplayMetrics().density);}
 GradientDrawable bg(int color,float radius){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(d(radius));return g;}
 GradientDrawable border(int color){GradientDrawable g=bg(color,18);g.setStroke(d(1),LINE);return g;}
 TextView text(String value,int size,int color,boolean bold){TextView t=new TextView(c);t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));t.setIncludeFontPadding(false);t.setLineSpacing(d(3),1);return t;}
 LinearLayout col(){LinearLayout l=new LinearLayout(c);l.setOrientation(1);return l;}
 LinearLayout row(){LinearLayout l=new LinearLayout(c);l.setOrientation(0);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
 void gap(LinearLayout parent,int height){parent.addView(new View(c),new LinearLayout.LayoutParams(1,d(height)));}
 LinearLayout card(LinearLayout parent,int color){LinearLayout l=col();l.setPadding(d(20),d(20),d(20),d(20));l.setBackground(bg(color,18));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=d(16);parent.addView(l,p);return l;}
 TextView pill(String value,boolean ready){TextView t=text(value,12,ready?TEAL:SUB,true);t.setPadding(d(12),d(7),d(12),d(7));t.setBackground(bg(ready?MINT:0xff303238,20));return t;}
 Button button(LinearLayout parent,String title,boolean primary,Runnable action){Button b=new Button(c);b.setText(title);b.setAllCaps(false);b.setTextSize(15);b.setTypeface(Typeface.create("sans-serif-medium",0));b.setTextColor(primary?PAPER:TEAL);b.setMinHeight(0);b.setMinimumHeight(0);b.setStateListAnimator(null);android.content.res.ColorStateList ripple=android.content.res.ColorStateList.valueOf(primary?0x22ffffff:0x22ffffff);b.setBackground(new RippleDrawable(ripple,bg(primary?TEAL:MINT,24),null));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,d(54));p.topMargin=d(10);parent.addView(b,p);b.setOnClickListener(v->action.run());return b;}
 TextView link(LinearLayout parent,String title,Runnable action){TextView t=text(title,14,TEAL,true);t.setGravity(Gravity.CENTER);t.setPadding(d(6),d(15),d(6),d(15));t.setMinHeight(d(48));parent.addView(t,new LinearLayout.LayoutParams(-1,-2));t.setOnClickListener(v->action.run());return t;}
 EditText input(LinearLayout parent,String title,String hint,String value,int type){TextView label=text(title,13,INK,true);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=d(16);lp.bottomMargin=d(8);parent.addView(label,lp);EditText e=new EditText(c);e.setInputType(type);e.setTextSize(16);e.setTextColor(INK);e.setHintTextColor(SUB);e.setText(value);e.setHint(hint);e.setPadding(d(15),d(14),d(15),d(14));e.setBackground(border(BG));e.setSingleLine((type&android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE)==0);e.setMinHeight(d(54));parent.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
 void section(LinearLayout p,String title){TextView t=text(title,18,INK,true);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=d(14);p.addView(t,lp);}
 View icon(String name,int color,int size){Glyph v=new Glyph(c,name,color);v.setLayoutParams(new LinearLayout.LayoutParams(d(size),d(size)));return v;}
 static final class Glyph extends View {
  final String name;final int color;final Paint p=new Paint(3);
  Glyph(Context c,String n,int col){super(c);name=n;color=col;setContentDescription(n);}
  protected void onDraw(Canvas canvas){super.onDraw(canvas);canvas.save();canvas.scale(getWidth()/24f,getHeight()/24f);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.7f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
   Path path=new Path();
   if(name.equals("home")){path.moveTo(3,11);path.lineTo(12,3.5f);path.lineTo(21,11);path.moveTo(5.5f,9);path.lineTo(5.5f,20);path.lineTo(18.5f,20);path.lineTo(18.5f,9);path.moveTo(10,20);path.lineTo(10,14);path.lineTo(14,14);path.lineTo(14,20);canvas.drawPath(path,p);}
   else if(name.equals("phone")){path.moveTo(5,3);path.lineTo(9,3);path.lineTo(11,8);path.lineTo(8,10.5f);path.cubicTo(9.5f,13.5f,11,15,14,16.5f);path.lineTo(16.5f,13.5f);path.lineTo(21,15.5f);path.lineTo(21,19);path.quadTo(21,21,18.5f,21);path.cubicTo(10,20,3,13,3,5);path.quadTo(3,3,5,3);canvas.drawPath(path,p);}
   else if(name.equals("inbox")){canvas.drawRoundRect(3,4,21,20,3,3,p);path.moveTo(3,13);path.lineTo(8,13);path.lineTo(10,16);path.lineTo(14,16);path.lineTo(16,13);path.lineTo(21,13);canvas.drawPath(path,p);}
   else if(name.equals("mic")){canvas.drawRoundRect(9,2,15,14,3,3,p);canvas.drawArc(5,5,19,18,0,180,false,p);canvas.drawLine(12,18,12,22,p);canvas.drawLine(8,22,16,22,p);}
   else if(name.equals("voice")){float[] h={5,10,17,10,5};for(int i=0;i<5;i++)canvas.drawLine(4+i*4,12-h[i]/2,4+i*4,12+h[i]/2,p);}
   else if(name.equals("settings")){canvas.drawCircle(12,12,3,p);for(int i=0;i<8;i++){double a=i*Math.PI/4;canvas.drawLine(12+(float)Math.cos(a)*7,12+(float)Math.sin(a)*7,12+(float)Math.cos(a)*9,12+(float)Math.sin(a)*9,p);}canvas.drawCircle(12,12,7,p);}
   else if(name.equals("arrow")){canvas.drawLine(5,12,19,12,p);canvas.drawLine(14,7,19,12,p);canvas.drawLine(14,17,19,12,p);}
   else if(name.equals("check")){path.moveTo(6,12);path.lineTo(10,16);path.lineTo(18,8);canvas.drawPath(path,p);}
   else if(name.equals("clock")){canvas.drawCircle(12,12,9,p);canvas.drawLine(12,7,12,12,p);canvas.drawLine(12,12,16,14,p);}
   else {canvas.drawCircle(12,12,7,p);}
   canvas.restore();
  }
 }
}
