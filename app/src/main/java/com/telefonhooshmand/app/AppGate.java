package com.telefonhooshmand.app;

import android.app.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;

final class AppGate {
    interface Answer {void accept(String value);}
    private final Activity a;
    private final DeviceVault vault;
    private final ExecutorService queue=Executors.newSingleThreadExecutor();
    private AlertDialog dialog;
    private int generation;
    AppGate(Activity a, DeviceVault vault){this.a=a;this.vault=vault;}
    private void notice(String t){Toast.makeText(a,t,Toast.LENGTH_LONG).show();}
    private void show(AlertDialog d){
        dialog=d;d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();
    }
    void cancel(){
        generation++;
        if(dialog!=null)dialog.dismiss();dialog=null;
    }
    void close(){cancel();queue.shutdownNow();}
    private void failed(boolean required){
        notice("دسترسی امن به قفل ممکن نیست.");
        if(required)a.finish();
    }
    void verify(boolean required,Runnable then){
        int request=generation;
        try{
            String type=vault.type();
            prompt(type,"تأیید قفل برنامه",required,value->queue.execute(()->{
                try{
                    boolean valid=vault.verify(value);
                    a.runOnUiThread(()->{
                        if(request!=generation||a.isFinishing())return;
                        if(valid)then.run();
                        else{notice("رمز نادرست است یا باید کمی صبر کنید.");verify(required,then);}
                    });
                }catch(Exception e){a.runOnUiThread(()->{if(request==generation)failed(required);});}
            }));
        }catch(Exception e){failed(required);}
    }
    void configure(Runnable done){
        if(vault.enabled())verify(false,()->choose(done));else choose(done);
    }
    private void choose(Runnable done){
        String[] options=vault.enabled()?new String[]{"پین","الگوی تصویری","گذرواژه","غیرفعال‌سازی قفل برنامه"}:
            new String[]{"پین","الگوی تصویری","گذرواژه"};
        show(new AlertDialog.Builder(a).setTitle("قفل برنامه").setItems(options,(dialog,i)->{
            if(i==3){
                try{vault.disable();done.run();}catch(Exception e){failed(false);}return;
            }
            String type=new String[]{"pin","pattern","password"}[i];
            int request=generation;
            prompt(type,"قفل جدید",false,first->prompt(type,"تکرار قفل",false,second->{
                if(!first.equals(second)){notice("مقادیر یکسان نیستند.");return;}
                queue.execute(()->{
                    try{
                        vault.replace(type,second);
                        a.runOnUiThread(()->{if(request==generation){notice("قفل ذخیره شد.");done.run();}});
                    }catch(Exception e){a.runOnUiThread(()->failed(false));}
                });
            }));
        }).create());
    }
    private void prompt(String type,String title,boolean required,Answer answer){
        LinearLayout box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(34,20,34,10);
        TextView help=new TextView(a);box.addView(help);
        EditText text=new EditText(a);text.setSingleLine(true);text.setSaveEnabled(false);
        text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(128)});
        if(android.os.Build.VERSION.SDK_INT>=26)text.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        StringBuilder selected=new StringBuilder();
        boolean pattern="pattern".equals(type);
        if(pattern){
            help.setText("حداقل ۴ نقطهٔ متفاوت را به ترتیب لمس کنید.");
            GridLayout grid=new GridLayout(a);grid.setColumnCount(3);grid.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            for(int i=1;i<=9;i++){
                final int digit=i;Button point=new Button(a);point.setText("●");point.setContentDescription("نقطه "+digit);
                point.setOnClickListener(v->{selected.append(digit);point.setEnabled(false);point.setText("✓");});
                GridLayout.LayoutParams lp=new GridLayout.LayoutParams();lp.width=0;lp.columnSpec=GridLayout.spec(GridLayout.UNDEFINED,1f);
                grid.addView(point,lp);
            }
            box.addView(grid);Button reset=new Button(a);reset.setText("شروع دوباره");
            reset.setOnClickListener(v->{selected.setLength(0);for(int i=0;i<9;i++){Button b=(Button)grid.getChildAt(i);b.setText("●");b.setEnabled(true);}});
            box.addView(reset);
        }else{
            boolean pin="pin".equals(type);
            help.setText(pin?"پین ۶ تا ۱۲ رقمی":"گذرواژه ۸ تا ۱۲۸ نویسه");
            text.setInputType(pin?InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD:
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            box.addView(text);
        }
        AlertDialog d=new AlertDialog.Builder(a).setTitle(title).setView(box).setCancelable(!required)
            .setNegativeButton(required?"خروج":"انصراف",(w,i)->{if(required)a.finish();})
            .setPositiveButton("تأیید",null).create();
        show(d);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=pattern?selected.toString():text.getText().toString();
            if("pin".equals(type))value=DialerInput.normalizeDigits(value);
            if(!DeviceVault.valid(type,value)){notice("مقدار واردشده معتبر نیست.");return;}
            text.setText("");d.dismiss();answer.accept(value);
        });
    }
}
