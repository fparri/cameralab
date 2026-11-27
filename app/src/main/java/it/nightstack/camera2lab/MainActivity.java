package it.nightstack.camera2lab;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.*;
import android.net.Uri;
import android.os.*;
import android.util.Size;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static it.nightstack.camera2lab.Jsons.*;

public final class MainActivity extends Activity {
    private static final int BG=0xff101216,SURFACE=0xff1B2027,TEXT=0xffE7E9EF,MUTED=0xffAEB5C0,ACCENT=0xffB9DFFF;
    private LinearLayout root,body;private TextView summary,status,results;private Spinner cameras,resolutions,mode;
    private Button run,frame,export,cancelButton,share,retry;private ProgressBar busy;private ImageView image;
    private CameraManager manager;private String[] ids={};private Size[] sizes={};private boolean running;private AtomicBoolean cancel;private Uri lastUri;private File retained;private String retainedName;private Bitmap thumb;private boolean destroyed;
    @Override public void onCreate(Bundle b){super.onCreate(b);manager=getSystemService(CameraManager.class);buildUi();if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.CAMERA},1);else loadCameras();}
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grants){super.onRequestPermissionsResult(requestCode,permissions,grants);if(requestCode==1&&grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)loadCameras();else status.setText("Permesso fotocamera necessario per le prove. Puoi abilitarlo nelle impostazioni Android.");}
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView text(String s,int sp,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);return t;}
    private void add(LinearLayout parent,View v,int margin){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(margin);parent.addView(v,lp);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private Button button(String label,boolean primary){Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setTextSize(15);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setTextColor(primary?BG:TEXT);b.setBackgroundTintList(ColorStateList.valueOf(primary?ACCENT:SURFACE));return b;}
    private Spinner spinner(){Spinner s=new Spinner(this,Spinner.MODE_DROPDOWN);s.setMinimumHeight(dp(48));s.setBackgroundTintList(ColorStateList.valueOf(MUTED));return s;}
    private void options(Spinner s,String[] labels){ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,labels);a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);}
    private void buildUi(){
        root=column();root.setBackgroundColor(BG);root.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(i.left,i.top,i.right,i.bottom);}else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));body=column();body.setPadding(dp(20),dp(18),dp(20),dp(24));scroll.addView(body);
        TextView title=text("Camera2 Lab",28,TEXT);title.setTypeface(null,Typeface.BOLD);add(body,title,0);add(body,text("NightStack · Diagnostica fotografica",14,MUTED),4);
        add(body,text("Fotocamera",14,ACCENT),24);cameras=spinner();add(body,cameras,3);summary=text("Lettura capacità…",14,MUTED);add(body,summary,5);
        add(body,text("Risoluzione YUV",14,ACCENT),18);resolutions=spinner();add(body,resolutions,3);
        add(body,text("Protocollo",14,ACCENT),18);mode=spinner();options(mode,new String[]{"Completo · esposizione, raffica, ISP","Esposizione e ISO","Raffica 8 fotogrammi","Elaborazione ISP"});add(body,mode,3);
        add(body,text("Per misurare la risposta alla luce, usa una scena ferma e mantieni invariati posizione e illuminazione. Nessun flash.",14,MUTED),10);
        frame=button("Inquadra · scatto di prova",false);add(body,frame,8);image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setAdjustViewBounds(true);image.setContentDescription("Ultimo scatto di prova YUV");image.setVisibility(View.GONE);body.addView(image,new LinearLayout.LayoutParams(-1,dp(220)));
        run=button("Avvia test",true);add(body,run,8);export=button("Esporta solo capacità Camera2",false);add(body,export,4);
        busy=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);busy.setIndeterminate(true);busy.setVisibility(View.GONE);add(body,busy,10);status=text("Seleziona la fotocamera principale.",14,MUTED);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);add(body,status,12);
        cancelButton=button("Interrompi e salva risultati parziali",false);cancelButton.setVisibility(View.GONE);add(body,cancelButton,4);
        results=text("",14,TEXT);results.setTextIsSelectable(true);add(body,results,12);
        share=button("Condividi ultimo ZIP",false);share.setVisibility(View.GONE);add(body,share,8);retry=button("Riprova esportazione ZIP",false);retry.setVisibility(View.GONE);add(body,retry,4);
        setContentView(root);root.requestApplyInsets();run.setEnabled(false);frame.setEnabled(false);export.setEnabled(false);
        cameras.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> parent,View view,int pos,long id){loadSizes(pos);}public void onNothingSelected(AdapterView<?> parent){}});
        run.setOnClickListener(v->start(mode.getSelectedItemPosition(),false));frame.setOnClickListener(v->start(LabRunner.PREVIEW,false));export.setOnClickListener(v->start(-1,true));cancelButton.setOnClickListener(v->{if(cancel!=null)cancel.set(true);status.setText("Interruzione richiesta…");cancelButton.setEnabled(false);});
        share.setOnClickListener(v->{if(lastUri==null)return;Intent i=new Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM,lastUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);i.setClipData(ClipData.newRawUri("Camera2 Lab",lastUri));startActivity(Intent.createChooser(i,"Condividi benchmark"));});retry.setOnClickListener(v->retryExport());
    }
    private void loadCameras(){try{ids=manager.getCameraIdList();String[] names=new String[ids.length];int selected=0;for(int i=0;i<ids.length;i++){if("0".equals(ids[i]))selected=i;try{CameraCharacteristics c=manager.getCameraCharacteristics(ids[i]);names[i]=ids[i]+" · "+Capabilities.facing(c.get(CameraCharacteristics.LENS_FACING))+" · "+Capabilities.level(c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL));}catch(Exception e){names[i]=ids[i]+" · non leggibile";}}options(cameras,names);if(ids.length>0){cameras.setSelection(selected);loadSizes(selected);}export.setEnabled(true);}catch(Exception e){status.setText("Errore lettura fotocamere: "+e);}}
    private void loadSizes(int index){if(index<0||index>=ids.length)return;try{CameraCharacteristics c=manager.getCameraCharacteristics(ids[index]);sizes=Capabilities.sizes(c,ImageFormat.YUV_420_888);String[] labels=new String[sizes.length];int preferred=0;for(int i=0;i<sizes.length;i++){Size s=sizes[i];labels[i]=String.format(Locale.ITALY,"%.2f MP · %d × %d",(long)s.getWidth()*s.getHeight()/1e6,s.getWidth(),s.getHeight());if(s.getWidth()==4000&&s.getHeight()==3000)preferred=i;}options(resolutions,labels);if(sizes.length>0)resolutions.setSelection(preferred);int[] caps=c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);summary.setText("Esposizione: "+c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)+" ns\nISO: "+c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)+"\nManual Sensor: "+(ProbeMath.contains(caps,1)?"dichiarato":"non dichiarato · test empirico")+"\nRAW: "+(Capabilities.sizes(c,ImageFormat.RAW_SENSOR).length>0?"formato esposto":"non esposto"));run.setEnabled(!running&&sizes.length>0);frame.setEnabled(!running&&sizes.length>0);}catch(Exception e){sizes=new Size[0];options(resolutions,new String[0]);summary.setText("Impossibile leggere configurazioni: "+e);run.setEnabled(false);frame.setEnabled(false);}}
    private void setRunning(boolean b){running=b;cameras.setEnabled(!b);resolutions.setEnabled(!b);mode.setEnabled(!b);run.setEnabled(!b&&sizes.length>0&&retained==null);frame.setEnabled(!b&&sizes.length>0&&retained==null);export.setEnabled(!b&&retained==null);busy.setVisibility(b?View.VISIBLE:View.GONE);cancelButton.setVisibility(b?View.VISIBLE:View.GONE);cancelButton.setEnabled(b);share.setEnabled(!b);retry.setEnabled(!b);getWindow().setFlags(b?WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON:0,WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}
    private void update(String s){runOnUiThread(()->{if(!destroyed)status.setText(s);});}
    private void start(int test,boolean capsOnly){
        if(running||retained!=null)return;if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},1);return;}
        int ci=cameras.getSelectedItemPosition(),ri=resolutions.getSelectedItemPosition();if(!capsOnly&&(ci<0||ci>=ids.length||ri<0||ri>=sizes.length))return;
        final String id=capsOnly?"":ids[ci];final Size size=capsOnly?null:sizes[ri];cancel=new AtomicBoolean();final AtomicBoolean token=cancel;setRunning(true);results.setText("");retry.setVisibility(View.GONE);
        new Thread(()->{
            File dir=null;boolean preserve=false;String name="Camera2Lab_"+new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date())+".zip";
            try{
                update("Lettura capacità…");JSONObject inventory=Capabilities.inspect(manager);
                dir=new File(getCacheDir(),"lab_"+UUID.randomUUID());if(!dir.mkdirs())throw new IOException("Cache non disponibile");
                if(!capsOnly){int bytes=ProbeMath.byteCount(size.getWidth(),size.getHeight());long frameBudget=test==LabRunner.ALL?25:test==LabRunner.MANUAL?8:test==LabRunner.BURST?12:test==LabRunner.ISP?10:1;long need=frameBudget*(bytes+bytes/2L)*(test==LabRunner.PREVIEW?1:2)+64L*1024*1024;long free=new StatFs(dir.getPath()).getAvailableBytes();if(free<need)throw new IOException(String.format(Locale.ITALY,"Spazio insufficiente: servono circa %.0f MB liberi, disponibili %.0f MB",need/1e6,free/1e6));if(bytes>48*1024*1024)throw new IOException("Dimensione oltre il limite prudenziale del laboratorio (48 MiB per buffer)");}
                JSONObject report;if(capsOnly)report=obj("schema",1,"app","Camera2 Lab 0.1.0","inventory",inventory);else{try(LabRunner runner=new LabRunner(this,id,size,dir,token,this::update)){report=runner.run(test,inventory);}}
                Exports.writeReport(dir,report);String details=summarize(report);File photo=new File(dir,"auto_baseline/frame_01.jpg");Bitmap preview=photo.exists()?thumbnail(photo,report.optInt("sensorOrientation")):null;
                if(test==LabRunner.PREVIEW){runOnUiThread(()->{if(!destroyed){showThumb(preview);results.setText(details);status.setText("Scatto di prova completato · non esportato");}});return;}
                update("Creazione ZIP in Download/Camera2Lab…");
                try{Uri uri=Exports.publish(this,dir,name);runOnUiThread(()->{if(!destroyed){lastUri=uri;share.setVisibility(View.VISIBLE);showThumb(preview);results.setText(details);status.setText("Salvato in Download/Camera2Lab/\n"+name);}});}catch(Exception e){preserve=true;File saved=dir;runOnUiThread(()->{if(!destroyed){retained=saved;retainedName=name;retry.setVisibility(View.VISIBLE);showThumb(preview);results.setText(details);status.setText("Esportazione fallita; dati conservati nella cache. "+e.getMessage());}});}
            }catch(Exception e){update("Errore: "+e.getMessage());}finally{if(dir!=null&&!preserve)Exports.delete(dir);runOnUiThread(()->{if(!destroyed)setRunning(false);});}
        },"Camera2Lab worker").start();
    }
    private void retryExport(){if(retained==null||running)return;File d=retained;String n=retainedName;setRunning(true);cancelButton.setVisibility(View.GONE);new Thread(()->{try{Uri uri=Exports.publish(this,d,n);Exports.delete(d);runOnUiThread(()->{if(!destroyed){retained=null;lastUri=uri;share.setVisibility(View.VISIBLE);retry.setVisibility(View.GONE);status.setText("Salvato in Download/Camera2Lab/\n"+n);}});}catch(Exception e){update("Esportazione fallita: "+e.getMessage());}finally{runOnUiThread(()->{if(!destroyed)setRunning(false);});}},"Camera2Lab export").start();}
    private Bitmap thumbnail(File f,int orientation){BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(f.getPath(),o);o.inSampleSize=Math.max(1,Math.max(o.outWidth,o.outHeight)/900);o.inJustDecodeBounds=false;Bitmap b=BitmapFactory.decodeFile(f.getPath(),o);if(b!=null&&orientation!=0){Matrix m=new Matrix();m.postRotate(orientation);Bitmap rotated=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),m,true);if(rotated!=b)b.recycle();return rotated;}return b;}
    private void showThumb(Bitmap b){if(b==null)return;image.setImageBitmap(b);image.setVisibility(View.VISIBLE);if(thumb!=null&&thumb!=b)thumb.recycle();thumb=b;}
    private String summarize(JSONObject report){StringBuilder s=new StringBuilder();JSONArray tests=report.optJSONArray("tests");if(tests==null)return "Inventario Camera2 esportato.";s.append("Esito · ").append(report.optString("state")).append('\n');if(report.has("error"))s.append(report.optString("error")).append('\n');for(int i=0;i<tests.length();i++){JSONObject t=tests.optJSONObject(i);if(t==null)continue;s.append('\n').append(t.optString("name").replace('_',' ')).append(" · ").append(t.optString("status"));JSONArray f=t.optJSONArray("frames");if(f!=null&&f.length()>0){JSONObject first=f.optJSONObject(0);if(first!=null&&!first.isNull("actualExposureNs"))s.append(String.format(Locale.ITALY,"\n  %.1f ms · ISO %d",first.optDouble("actualExposureNs")/1e6,first.optInt("actualIso")));if(first!=null&&!first.isNull("manualVerdict"))s.append(" · ").append(first.optString("manualVerdict"));}if(t.has("matchedFrames"))s.append("\n  ").append(t.optInt("matchedFrames")).append('/').append(t.optInt("expectedFrames")).append(" frame associati");if(t.has("sensorTimestampFps"))s.append(String.format(Locale.ITALY," · %.2f fps",t.optDouble("sensorTimestampFps")));if(t.has("reason"))s.append("\n  ").append(t.optString("reason"));}return s.toString();}
    @Override protected void onPause(){super.onPause();if(running&&cancel!=null)cancel.set(true);}
    @Override protected void onDestroy(){destroyed=true;if(cancel!=null)cancel.set(true);if(thumb!=null)thumb.recycle();super.onDestroy();}
}
