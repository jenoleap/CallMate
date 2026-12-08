package lk.callmate.community;
import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;

/** App-owned confirmations share the same typography, spacing and buttons as the UI. */
final class AppDialog {
 static final class Builder {
  final Context c;String title="",message="",positive="",negative="",neutral="";View custom;
  DialogInterface.OnClickListener yes,no,other;
  Builder(Context context){c=context;}
  Builder setTitle(String value){title=value;return this;}
  Builder setMessage(String value){message=value;return this;}
  Builder setView(View view){custom=view;return this;}
  Builder setPositiveButton(String text,DialogInterface.OnClickListener click){positive=text;yes=click;return this;}
  Builder setNegativeButton(String text,DialogInterface.OnClickListener click){negative=text;no=click;return this;}
  Builder setNeutralButton(String text,DialogInterface.OnClickListener click){neutral=text;other=click;return this;}
  Dialog show(){
   Ui u=new Ui(c);Dialog dialog=new Dialog(c);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
   LinearLayout content=u.col();content.setPadding(u.d(24),u.d(26),u.d(24),u.d(22));content.setBackground(u.bg(Ui.PAPER,26));
   content.addView(u.text(title,23,Ui.INK,true));u.gap(content,16);
   if(!message.isEmpty()||custom!=null){ScrollView scroll=new ScrollView(c);LinearLayout inner=u.col();if(!message.isEmpty()){TextView text=u.text(message,15,Ui.SUB,false);text.setTextIsSelectable(true);inner.addView(text);}if(custom!=null)inner.addView(custom);scroll.addView(inner);int limit=(int)(c.getResources().getDisplayMetrics().heightPixels*.42);inner.measure(View.MeasureSpec.makeMeasureSpec(c.getResources().getDisplayMetrics().widthPixels-u.d(88),View.MeasureSpec.AT_MOST),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));content.addView(scroll,new LinearLayout.LayoutParams(-1,Math.min(limit,inner.getMeasuredHeight())));u.gap(content,12);}
   if(!positive.isEmpty())u.button(content,positive,true,()->{dialog.dismiss();if(yes!=null)yes.onClick(dialog,DialogInterface.BUTTON_POSITIVE);});
   if(!neutral.isEmpty())u.button(content,neutral,false,()->{dialog.dismiss();if(other!=null)other.onClick(dialog,DialogInterface.BUTTON_NEUTRAL);});
   if(!negative.isEmpty())u.link(content,negative,()->{dialog.dismiss();if(no!=null)no.onClick(dialog,DialogInterface.BUTTON_NEGATIVE);});
   dialog.setContentView(content);Window window=dialog.getWindow();if(window!=null){window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);WindowManager.LayoutParams p=window.getAttributes();p.dimAmount=.25f;window.setAttributes(p);}dialog.show();if(window!=null)window.setLayout(c.getResources().getDisplayMetrics().widthPixels-u.d(40),-2);return dialog;
  }
 }
}
