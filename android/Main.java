package org.suisheng.community;
import android.app.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.graphics.drawable.GradientDrawable;
import android.content.*;
import android.media.*;
import android.text.InputType;
import java.io.*;
import java.net.*;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.json.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public class Main extends Activity {
 final String base="https://__LAN_IP__:8766";
 final int green=0xff006654,ink=0xff133930;
 LinearLayout col; TextView state; EditText pin,text; Button mic;
 Switch ai,auto; SharedPreferences prefs; String original="";
 ExecutorService queue=Executors.newSingleThreadExecutor();
 volatile boolean held,discard; boolean busy; SSLSocketFactory ssl;
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 void color(TextView v,int bg,int fg){
  GradientDrawable g=new GradientDrawable();g.setColor(bg);g.setCornerRadius(dp(17));v.setBackground(g);v.setTextColor(fg);
 }
 <T extends TextView>T put(LinearLayout box,T v,String s,int size){
  v.setText(s);v.setTextSize(size);v.setTextColor(ink);v.setPadding(dp(10),dp(11),dp(10),dp(11));
  boolean row=box!=col;LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(row?0:-1,-2,row?1:0);
  p.setMargins(dp(3),dp(4),dp(3),dp(4));box.addView(v,p);return v;
 }
 LinearLayout row(){LinearLayout r=new LinearLayout(this);col.addView(r,-1,-2);return r;}
 Button btn(LinearLayout r,String s,Runnable f){
  Button b=put(r,new Button(this),s,16);color(b,-1,ink);b.setOnClickListener(v->{if(!busy)f.run();});return b;
 }
 public void onCreate(Bundle b){
  super.onCreate(b);prefs=getSharedPreferences("local",0);
  getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  getWindow().setStatusBarColor(green);getWindow().setNavigationBarColor(ink);
  home();
 }
 void home(){
  ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(0xffeff5f2);
  col=new LinearLayout(this);col.setOrientation(1);col.setPadding(dp(15),dp(20),dp(15),dp(18));scroll.addView(col);setContentView(scroll);
  put(col,new TextView(this),"随声输入",28).setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
  state=put(col,new TextView(this),"电脑  ·  __LAN_IP__",15);
  if(!prefs.contains("token")){
   put(col,new TextView(this),"在电脑打开「随声手机配对」，输入六位配对码。连接后，原先的 Edge 配对会失效。",17);
   pin=put(col,new EditText(this),"",26);pin.setHint("输入配对码");pin.setInputType(InputType.TYPE_CLASS_NUMBER);
   color(btn(col,"连接电脑",()->{String s=pin.getText().toString();if(!s.matches("[0-9]{6}")){say("请输入六位数字");return;}
    job("正在连接…",()->{String t=call("pair",s.getBytes(UTF_8)).getString("token");prefs.edit().putString("token",t).commit();ui(this::home);});}),green,-1);return;
  }
  ai=put(col,new Switch(this),"识别后润色",16);ai.setChecked(prefs.getBoolean("ai",false));ai.setOnCheckedChangeListener((v,c)->prefs.edit().putBoolean("ai",c).apply());
  auto=put(col,new Switch(this),"松开自动输入电脑",16);
  mic=btn(col,"按住说话",()->{});mic.setTextSize(23);mic.setHeight(dp(113));color(mic,green,-1);
  mic.setOnTouchListener((v,e)->{
   switch(e.getActionMasked()){
    case MotionEvent.ACTION_DOWN:
     if(busy)return true;
     if(checkSelfPermission("android.permission.RECORD_AUDIO")!=0){requestPermissions(new String[]{"android.permission.RECORD_AUDIO"},1);return true;}
     v.getParent().requestDisallowInterceptTouchEvent(true);
     discard=false;held=true;mic.setText("准备中…");boolean a=ai.isChecked(),p=auto.isChecked();
     job("准备麦克风…",()->record(a,p));break;
    case MotionEvent.ACTION_CANCEL:discard=true;held=false;break;
    case MotionEvent.ACTION_UP:held=false;break;
   }return true;});
  put(col,new TextView(this),"每次最多 30 秒 · 先在电脑点好输入框",14);
  text=put(col,new EditText(this),"",18);text.setHint("识别结果可在这里修改");text.setMinLines(3);text.setGravity(Gravity.TOP);color(text,-1,ink);
  LinearLayout r=row();btn(r,"原文",()->{if(!original.isEmpty())text.setText(original);});
  btn(r,"润色",()->{String t=text.getText().toString();if(!t.trim().isEmpty())job("正在润色…",()->{String s=call("polish",t.getBytes(UTF_8)).getString("text");ui(()->{original=t;text.setText(s);say("请核对内容");});});});
  color(btn(r,"发送",()->send("paste")),green,-1);
  r=row();btn(r,"复制到电脑",()->send("copy"));btn(r,"撤销",()->confirm("撤销电脑当前操作？",()->send("undo")));btn(r,"回车",()->confirm("向电脑当前窗口发送回车？",()->send("enter")));
  btn(col,"重新配对",()->confirm("清除本机配对信息？",()->{prefs.edit().clear().apply();home();}));
  put(col,new TextView(this),"发送会覆盖电脑剪贴板。请避开密码框。",14);
  job("连接中…",()->{call("ping",new byte[0]);say("已连接  ·  本地识别");});
 }
 void confirm(String s,Runnable r){new AlertDialog.Builder(this).setMessage(s).setPositiveButton("确认",(d,i)->r.run()).setNegativeButton("取消",null).show();}
 void send(String p){String t=text.getText().toString();job("正在发送…",()->output(p,t,""));}
 void output(String p,String t,String ticket)throws Exception{
  call(p,new JSONObject().put("text",t).put("ticket",ticket).toString().getBytes(UTF_8));say(p.equals("copy")?"已复制到电脑":"已发送");
 }
 void ui(Runnable r){runOnUiThread(()->{if(!isDestroyed())r.run();});}
 void say(String s){ui(()->state.setText(s));}
 interface Work{void run()throws Exception;}
 void job(String msg,Work w){
  busy=true;say(msg);queue.execute(()->{try{w.run();}
   catch(SSLException e){say("证书验证失败，请核对时间或更新应用");}
   catch(IOException e){say("连接失败，请检查 WiFi 和电脑服务");}
   catch(Exception e){say(e.getMessage()==null?"操作未完成":e.getMessage());}
   finally{ui(()->{busy=false;if(mic!=null){color(mic,green,-1);mic.setText("按住说话");}});}
  });
 }
 void record(boolean polish,boolean paste)throws Exception{
  String ticket=paste?call("start",new byte[0]).getString("ticket"):"";
  if(!held){say("请按住再说话");return;}
  int min=AudioRecord.getMinBufferSize(16000,16,2);
  AudioRecord ar=new AudioRecord(MediaRecorder.AudioSource.MIC,16000,16,2,Math.max(8192,min*2));
  ByteArrayOutputStream data=new ByteArrayOutputStream();byte[] block=new byte[1600];
  try{
   ar.startRecording();if(ar.getRecordingState()!=3)throw new Exception("请允许麦克风权限");
   ui(()->{color(mic,0xffb3452e,-1);mic.setText("松开结束");});int sec=-1;
   while(held&&data.size()<960000){int n=ar.read(block,0,block.length);if(n<=0)throw new Exception("无法录音");data.write(block,0,n);
    if(sec!=data.size()/32000){sec=data.size()/32000;say("正在听   "+sec+" / 30 秒");}}
  }finally{ar.release();held=false;}
  if(discard||data.size()<10000){say("录音已取消或时间太短");return;}
  ui(()->{color(mic,green,-1);mic.setText("处理中…");});say("电脑正在识别…");
  JSONObject j=call(polish?"ai":"raw",data.toByteArray());String t=j.getString("text");
  ui(()->{original=j.optString("raw",t);text.setText(t);say("识别完成，请核对");});
  if(paste&&!discard)output("paste",t,ticket);
 }
 JSONObject call(String path,byte[] body)throws Exception{
  if(ssl==null){
   KeyStore ks=KeyStore.getInstance(KeyStore.getDefaultType());ks.load(null,null);
   try(InputStream in=getResources().openRawResource(R.raw.desktop)){ks.setCertificateEntry("desktop",CertificateFactory.getInstance("X.509").generateCertificate(in));}
   TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(ks);
   SSLContext context=SSLContext.getInstance("TLS");context.init(null,tm.getTrustManagers(),null);ssl=context.getSocketFactory();
  }
  HttpsURLConnection c=(HttpsURLConnection)new URL(base+"/"+path).openConnection();
  try{
   c.setSSLSocketFactory(ssl);c.setInstanceFollowRedirects(false);c.setConnectTimeout(6000);c.setReadTimeout(90000);c.setDoOutput(true);
   c.setRequestMethod("POST");c.setRequestProperty("Origin",base);c.setRequestProperty("Authorization","Bearer "+prefs.getString("token",""));c.setRequestProperty("Content-Type","application/octet-stream");c.setFixedLengthStreamingMode(body.length);
   try(OutputStream o=c.getOutputStream()){o.write(body);}
   try(BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),UTF_8))){
    JSONObject j=new JSONObject(r.readLine());if(j.has("error"))throw new Exception(j.getString("error"));if(j.optBoolean("pair"))throw new Exception("配对已失效，请重新配对");return j;}
  }finally{c.disconnect();}
 }
 protected void onPause(){discard=true;held=false;super.onPause();}
 protected void onDestroy(){queue.shutdownNow();super.onDestroy();}
 public void onRequestPermissionsResult(int c,String[]p,int[]g){super.onRequestPermissionsResult(c,p,g);say(g.length>0&&g[0]==0?"已允许，请重新按住说话":"请在应用权限中允许录音");}
}
