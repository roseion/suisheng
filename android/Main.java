package org.suisheng.community;

import static java.nio.charset.StandardCharsets.UTF_8;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.json.*;

public class Main extends Activity {
  final String base = "https://__LAN_IP__:8766";
  final String[] styles = {"原文", "智能整理", "微信聊天", "正式办公", "AI 提示词"},
      modes = {"点击启停", "按住说话", "连续听写"},
      keys = {"raw", "clean", "chat", "office", "prompt"};
  int green, ink, bg, card, dim;
  SharedPreferences prefs;
  SSLSocketFactory ssl;
  LinearLayout col;
  TextView state, clock;
  EditText pin, text;
  Button mic, pause, cancel, style, mode;
  Switch auto;
  Wave wave;
  String original = "", draft = "";
  boolean busy, foreground;
  volatile boolean offline;
  ExecutorService queue = Executors.newSingleThreadExecutor();
  Handler loop = new Handler(Looper.getMainLooper());
  Session session;

  int dp(int x) {
    return (int) (getResources().getDisplayMetrics().density * x + .5);
  }

  void color(TextView v, int bg, int fg) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(bg);
    d.setCornerRadius(dp(16));
    v.setBackground(d);
    v.setTextColor(fg);
  }

  <T extends TextView> T put(LinearLayout b, T v, String s, int size) {
    v.setText(s);
    v.setTextColor(ink);
    v.setTextSize(size);
    v.setPadding(dp(8), dp(9), dp(8), dp(9));
    boolean row = b != col;
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(row ? 0 : -1, -2, row ? 1 : 0);
    p.setMargins(dp(3), dp(3), dp(3), dp(3));
    b.addView(v, p);
    return v;
  }

  LinearLayout row() {
    LinearLayout b = new LinearLayout(this);
    col.addView(b, -1, -2);
    return b;
  }

  Button button(LinearLayout b, String s, Runnable f) {
    Button v = put(b, new Button(this), s, 15);
    v.setMinWidth(0);
    v.setMinimumWidth(0);
    v.setAllCaps(false);
    color(v, card, ink);
    v.setOnClickListener(x -> f.run());
    return v;
  }

  Button btn(LinearLayout b, String s, Runnable f) {
    return button(
        b,
        s,
        () -> {
          if (!busy && session == null) f.run();
          else say("请先结束当前任务");
        });
  }

  void ui(Runnable f) {
    runOnUiThread(
        () -> {
          if (!isDestroyed()) f.run();
        });
  }

  void say(String s) {
    ui(() -> state.setText(s));
  }

  boolean opt(String k) {
    return prefs.getBoolean(k, false);
  }

  int styleId() {
    return prefs.getInt("style", 0);
  }

  int modeId() {
    return prefs.getInt("mode", 0);
  }

  public void onCreate(Bundle b) {
    super.onCreate(b);
    prefs = getSharedPreferences("local", 0);
    home();
    loop.postDelayed(reconnect, 6000);
  }

  void home() {
    boolean dark = opt("dark");
    bg = dark ? 0xff10221f : 0xffeef5f1;
    card = dark ? 0xff203934 : -1;
    ink = dark ? 0xffe6fff7 : 0xff123c32;
    dim = dark ? 0xffa1c5bb : 0xff486a60;
    green = 0xff006953;
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().setStatusBarColor(green);
    getWindow().setNavigationBarColor(green);
    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(bg);
    col = new LinearLayout(this);
    col.setOrientation(1);
    col.setPadding(dp(12), dp(12), dp(12), dp(22));
    scroll.addView(col);
    setContentView(scroll);
    LinearLayout r = row();
    put(r, new TextView(this), "随声  2.0", 23).setTypeface(Typeface.DEFAULT_BOLD);
    if (prefs.contains("token")) {
      btn(r, "历史", this::history);
      btn(r, "设置", this::settings);
    }
    state = put(col, new TextView(this), "本地语音输入", 14);
    state.setTextColor(dim);
    if (!prefs.contains("token")) {
      put(col, new TextView(this), "在电脑打开「随声配对」，输入六位配对码。", 17);
      pin = put(col, new EditText(this), "", 26);
      pin.setInputType(2);
      color(pin, card, ink);
      color(
          btn(
              col,
              "连接电脑",
              () -> {
                String s = pin.getText().toString();
                if (!s.matches("[0-9]{6}")) {
                  say("请输入六位数字");
                  return;
                }
                job(
                    "正在连接…",
                    () -> {
                      String t = call("pair", s.getBytes(UTF_8)).getString("token");
                      prefs.edit().putString("token", t).commit();
                      ui(this::home);
                    });
              }),
          green,
          -1);
      return;
    }
    r = row();
    mode = btn(r, modes[modeId()] + " ▾", () -> choose("录音方式", modes, "mode"));
    style = btn(r, styles[styleId()] + " ▾", () -> choose("输出风格", styles, "style"));
    wave = new Wave();
    col.addView(wave, -1, dp(48));
    clock = put(col, new TextView(this), "00:00", 18);
    clock.setGravity(17);
    mic =
        button(
            col,
            "",
            () -> {
              if (modeId() != 1) toggle();
            });
    mic.setTextSize(22);
    mic.setHeight(dp(78));
    mic.setOnTouchListener(
        (v, e) -> {
          if (modeId() != 1) return false;
          int k = e.getActionMasked();
          if (k == 0) {
            v.getParent().requestDisallowInterceptTouchEvent(true);
            start();
          } else if (k == 1) stop(false);
          else if (k == 3) stop(true);
          return true;
        });
    r = row();
    pause =
        button(
            r,
            "暂停",
            () -> {
              if (session != null) {
                session.paused = !session.paused;
                if (!session.paused) say("正在听…");
              }
              refresh();
            });
    cancel = button(r, "取消本次", () -> stop(true));
    auto = put(col, new Switch(this), "结束后自动输入电脑", 15);
    text = put(col, new EditText(this), draft, 17);
    text.setHint("识别结果会逐段显示在这里");
    text.setHintTextColor(dim);
    text.setGravity(Gravity.TOP);
    text.setMinLines(3);
    text.setMaxLines(7);
    color(text, card, ink);
    r = row();
    btn(
        r,
        "原文",
        () -> {
          if (!original.isEmpty()) text.setText(original);
        });
    btn(r, "润色", this::improve);
    color(btn(r, "发送", () -> send("paste")), green, -1);
    r = row();
    btn(r, "复制", () -> send("copy"));
    btn(r, "撤销", () -> confirm("撤销电脑当前操作？", () -> send("undo")));
    btn(r, "回车", () -> confirm("向电脑发送回车？", () -> send("enter")));
    r = row();
    btn(r, "词库", this::dictionary);
    btn(r, "电脑遥控", this::remote);
    btn(r, "更多", this::settings);
    put(col, new TextView(this), "发送覆盖剪贴板。请勿在密码框使用。", 13).setTextColor(dim);
    refresh();
    loop.postDelayed(
        () -> {
          if (session == null && !busy && prefs.contains("token"))
            job(
                "连接中…",
                () -> {
                  call("ping", new byte[0]);
                  say("●  已连接电脑   ·   本地识别");
                });
        },
        350);
  }

  void choose(String title, String[] list, String key) {
    new AlertDialog.Builder(this)
        .setTitle(title)
        .setItems(
            list,
            (d, i) -> {
              prefs.edit().putInt(key, i).apply();
              refresh();
            })
        .show();
  }

  void refresh() {
    Session s = session;
    boolean active = s != null && s.running;
    if (active && s.paused) say(s.commands ? "暂停写入 · 仍在监听继续指令" : "已暂停 · 麦克风关闭");
    mode.setText(modes[modeId()] + " ▾");
    style.setText(styles[styleId()] + " ▾");
    mic.setText(
        active
            ? (modeId() == 1 ? "松开结束" : "点击结束")
            : s != null ? "正在整理…" : modeId() == 1 ? "按住说话" : "点击开始说话");
    color(mic, active ? 0xffb94232 : green, -1);
    pause.setText(active && s.paused ? "继续" : "暂停");
    pause.setEnabled(active && modeId() != 1);
    cancel.setEnabled(s != null);
    text.setEnabled(s == null);
    text.setTextColor(ink);
    auto.setEnabled(s == null);
  }

  class Wave extends View {
    float[] a = new float[48];
    Paint pen = new Paint(1);

    Wave() {
      super(Main.this);
      pen.setStrokeCap(Paint.Cap.ROUND);
    }

    void push(float v) {
      System.arraycopy(a, 1, a, 0, 47);
      a[47] = v;
      invalidate();
    }

    protected void onDraw(Canvas c) {
      float w = getWidth() / 48f, h = getHeight() / 2f;
      pen.setStrokeWidth(w * .5f);
      for (int i = 0; i < 48; i++) {
        pen.setColor(a[i] > .03 ? 0xff18ad88 : 0xff82b9ab);
        float y = h * Math.min(.88f, .05f + a[i]);
        c.drawLine(w * (i + .5f), h - y, w * (i + .5f), h + y, pen);
      }
    }
  }

  void confirm(String title, Runnable f) {
    if (foreground)
      new AlertDialog.Builder(this)
          .setMessage(title)
          .setPositiveButton("确认", (d, i) -> f.run())
          .setNegativeButton("取消", null)
          .show();
  }

  interface Work {
    void run() throws Exception;
  }

  String error(Exception e) {
    return e instanceof SSLException
        ? "证书验证失败，请核对时间和版本"
        : e instanceof IOException ? "网络断开，请检查电脑和 WiFi" : String.valueOf(e.getMessage());
  }

  void job(String msg, Work f) {
    if (busy || isDestroyed()) return;
    busy = true;
    say(msg);
    queue.execute(
        () -> {
          try {
            f.run();
          } catch (Exception e) {
            say(error(e));
          } finally {
            ui(() -> busy = false);
          }
        });
  }

  void send(String p) {
    String t = text.getText().toString();
    job("正在发送…", () -> output(p, t, ""));
  }

  void output(String p, String t, String ticket) throws Exception {
    call(p, new JSONObject().put("text", t).put("ticket", ticket).toString().getBytes(UTF_8));
    say(p.equals("copy") ? "已复制到电脑" : "已发送");
  }

  void toggle() {
    if (session == null) start();
    else if (session.running) stop(false);
  }

  void start() {
    if (busy || session != null) return;
    if (checkSelfPermission("android.permission.RECORD_AUDIO") != 0) {
      requestPermissions(new String[] {"android.permission.RECORD_AUDIO"}, 1);
      return;
    }
    session = new Session();
    text.setText("");
    refresh();
    say("正在打开麦克风…");
    session.begin();
  }

  void stop(boolean abort) {
    Session s = session;
    if (s == null) return;
    s.running = false;
    if (abort) {
      s.cancelled = true;
      s.pending.clear();
      s.reader.interrupt();
      text.setText(s.before);
      session = null;
      say("已取消");
    } else say("正在处理剩余语音…");
    refresh();
  }

  class Session {
    volatile boolean running = true, paused, cancelled, failed, background, ended;
    String before = text.getText().toString(), ticket = "", raw = "", result = "", problem = "";
    int m = modeId(), sty = styleId();
    boolean paste = auto.isChecked(), commands = opt("commands"), wantSend;
    BlockingQueue<byte[]> pending = new LinkedBlockingQueue<>();
    Thread reader = new Thread(this::capture);

    void begin() {
      reader.start();
      queue.execute(this::process);
    }

    void show(String msg) {
      ui(
          () -> {
            if (session == this) say(msg);
          });
    }

    void flush(ByteArrayOutputStream buf, int voiced) {
      if (voiced >= 3 && buf.size() >= 9600) pending.add(buf.toByteArray());
      buf.reset();
    }

    void capture() {
      AudioRecord a = null;
      int quiet = 0, voice = 0, total = 0;
      float floor = 110;
      ByteArrayOutputStream buf = new ByteArrayOutputStream();
      try {
        a =
            new AudioRecord(
                MediaRecorder.AudioSource.MIC,
                16000,
                16,
                2,
                Math.max(8192, AudioRecord.getMinBufferSize(16000, 16, 2) * 2));
        byte[] b = new byte[1600];
        boolean live = false;
        while (running) {
          if (paused && !commands) {
            if (live) {
              a.stop();
              live = false;
              flush(buf, voice);
              voice = quiet = 0;
              show("已暂停 · 麦克风已关闭");
            }
            Thread.sleep(80);
            continue;
          }
          if (!live) {
            a.startRecording();
            live = true;
            show("正在听 · 说完停顿即可分段");
          }
          int n = a.read(b, 0, b.length);
          if (n <= 0) throw new Exception("录音失败，请检查权限");
          double sum = 0;
          for (int i = 1; i < n; i += 2) {
            int v = (b[i] << 8) | (b[i - 1] & 255);
            sum += v * v;
          }
          float level = (float) Math.sqrt(sum / (n / 2));
          if (level > Math.max(120, floor * 2.3)) {
            voice++;
            quiet = 0;
          } else {
            quiet++;
            floor = .96f * floor + .04f * level;
          }
          buf.write(b, 0, n);
          if (!paused) total += n;
          int sec = total / 32000;
          ui(
              () -> {
                if (session == this) {
                  wave.push(level / 3200);
                  clock.setText(String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60));
                }
              });
          if ((quiet >= (m == 2 ? 10 : 18) && buf.size() >= 24000)
              || buf.size() >= ((m == 2 ? 8 : 16) * 32000)
              || ((quiet > 4) && buf.size() > 192000)) {
            flush(buf, voice);
            voice = quiet = 0;
          }
          if (total >= 57600000) running = false;
          if (pending.size() > 28) throw new Exception("网络积压，已停止录音，等待转写");
        }
        if (!cancelled) flush(buf, voice);
      } catch (Exception e) {
        if (!cancelled) {
          problem = error(e);
          failed = true;
        }
      } finally {
        if (a != null) a.release();
        running = false;
        ended = true;
        ui(
            () -> {
              if (session == this) refresh();
            });
      }
    }

    JSONObject retry(byte[] input) throws Exception {
      for (int i = 0; ; i++) {
        if (cancelled) throw new InterruptedException();
        try {
          return call("segment", input);
        } catch (IOException e) {
          if (i >= 6 || e instanceof SSLException) throw e;
          show("连接中断 · 正在重试 " + (i + 1) + "/6");
          Thread.sleep(1500);
        }
      }
    }

    boolean command(String s) {
      if (!commands) return false;
      String k = s.replaceAll("[，。！？、,.!？? ]", "").replace("随身", "随声");
      if (k.equals("随声继续")) {
        paused = false;
        show("已继续");
      } else if (paused) return true;
      else if (k.equals("随声暂停")) {
        paused = true;
        show("已暂停写入 · 仍在听继续指令");
      } else if (k.equals("随声换行")) raw += "\n";
      else if (k.equals("随声删除上一句")) raw = raw.replaceFirst("[^。！？\\n]+[。！？]?\\s*$", "");
      else if (k.equals("随声发送")) {
        wantSend = true;
        running = false;
        paste = false;
      } else if (k.equals("随声撤销") || k.equals("随声复制")) {
        String t = raw;
        ui(
            () -> {
              if (session == this)
                confirm(k + "？", () -> queueControl(k.endsWith("复制") ? "copy" : "undo", t));
            });
      } else return false;
      ui(
          () -> {
            if (session == this) refresh();
          });
      return true;
    }

    void process() {
      try {
        if (paste)
          try {
            ticket = call("start", new byte[0]).getString("ticket");
          } catch (Exception e) {
            paste = false;
          }
        while (!ended || !pending.isEmpty()) {
          if (cancelled) return;
          byte[] data = pending.poll(250, TimeUnit.MILLISECONDS);
          if (data == null) continue;
          String part = retry(data).getString("text").trim();
          if (cancelled) return;
          if (part.isEmpty()) continue;
          if (!command(part)) raw += replaceWords(part);
          String shown = raw;
          ui(
              () -> {
                if (session == this) {
                  text.setText(shown);
                  text.setSelection(shown.length());
                  if (!paused) say("已识别 " + shown.length() + " 字 · 待处理 " + pending.size() + " 段");
                }
              });
        }
        if (cancelled) return;
        if (!raw.trim().isEmpty() && sty > 0 && !failed) {
          show("正在按段整理…");
          result = polished(raw, sty, this);
        }
      } catch (Exception e) {
        failed = true;
        problem = error(e);
        running = false;
      } finally {
        if (!cancelled) {
          String value = result.isEmpty() ? raw : result;
          ui(
              () -> {
                if (session != this) return;
                session = null;
                refresh();
                if (!value.isEmpty()) {
                  original = raw;
                  text.setText(value);
                  save(raw, value);
                } else text.setText(before);
                if (failed) {
                  say(problem + " · 未自动发送");
                  return;
                }
                if (value.trim().isEmpty()) {
                  say("没有识别到语音");
                  return;
                }
                say("已完成 · " + value.length() + " 字");
                if (wantSend && foreground)
                  confirm("把文字输入电脑并发送回车？", () -> job("正在发送…", () -> output("submit", value, "")));
                else if (paste && !ticket.isEmpty() && !background && foreground)
                  job("正在输入…", () -> output("paste", value, ticket));
              });
        }
      }
    }
  }

  void queueControl(String op, String t) {
    new Thread(
            () -> {
              try {
                output(op, t, "");
              } catch (Exception e) {
                say(error(e));
              }
            })
        .start();
  }

  String polished(String t, int id, Session s) throws Exception {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < t.length(); ) {
      if (s != null && s.cancelled) throw new InterruptedException();
      int j = Math.min(i + 420, t.length());
      if (j < t.length()) {
        int end = j;
        while (end > i + 200 && "。！？\n".indexOf(t.charAt(end - 1)) < 0) end--;
        if (end > i + 200) j = end;
      }
      if (j < t.length() && Character.isHighSurrogate(t.charAt(j - 1))) j--;
      String piece = t.substring(i, j);
      i = j;
      String v =
          call(
                  "style",
                  new JSONObject()
                      .put("text", piece)
                      .put("mode", keys[id])
                      .toString()
                      .getBytes(UTF_8))
              .getString("text");
      b.append(v.isEmpty() ? piece : v);
      if (piece.endsWith("\n")) b.append('\n');
    }
    return b.toString();
  }

  void improve() {
    String t = text.getText().toString();
    if (t.trim().isEmpty()) return;
    int id = Math.max(1, styleId());
    job(
        "正在润色…",
        () -> {
          String v = polished(t, id, null);
          ui(
              () -> {
                original = t;
                text.setText(v);
                save(t, v);
                say("请核对内容");
              });
        });
  }

  String replaceWords(String t) {
    for (String line : prefs.getString("dict", "").split("\n")) {
      String[] pair = line.split("=", 2);
      if (pair.length == 2 && !pair[0].trim().isEmpty())
        t = t.replace(pair[0].trim(), pair[1].trim());
    }
    return t;
  }

  void dictionary() {
    EditText e = new EditText(this);
    e.setMinLines(5);
    e.setHint("乌班图=Ubuntu\n扣得克斯=Codex");
    e.setText(prefs.getString("dict", ""));
    new AlertDialog.Builder(this)
        .setTitle("词库 · 每行 误识别词=正确词")
        .setView(e)
        .setPositiveButton(
            "保存", (d, i) -> prefs.edit().putString("dict", e.getText().toString()).apply())
        .setNeutralButton(
            "保存并应用",
            (d, i) -> {
              prefs.edit().putString("dict", e.getText().toString()).apply();
              text.setText(replaceWords(text.getText().toString()));
            })
        .setNegativeButton("取消", null)
        .show();
  }

  JSONArray records() {
    JSONArray a = new JSONArray();
    long days = prefs.getInt("days", 7);
    try {
      JSONArray prev = new JSONArray(prefs.getString("history", "[]"));
      for (int i = 0; i < prev.length(); i++) {
        JSONObject j = prev.getJSONObject(i);
        if (j.optBoolean("star")
            || System.currentTimeMillis() - j.getLong("time") < days * 86400000L) a.put(j);
      }
    } catch (Exception ignored) {
    }
    store(a);
    return a;
  }

  void store(JSONArray a) {
    prefs.edit().putString("history", a.toString()).apply();
  }

  void save(String raw, String out) {
    if (!opt("keep")) return;
    try {
      JSONArray a = records();
      a.put(
          new JSONObject().put("time", System.currentTimeMillis()).put("raw", raw).put("out", out));
      while (a.length() > 60 || a.toString().length() > 300000) {
        int i = 0;
        while (i < a.length() - 1 && a.getJSONObject(i).optBoolean("star")) i++;
        a.remove(i);
      }
      store(a);
    } catch (Exception ignored) {
    }
  }

  void history() {
    JSONArray a = records();
    String[] list = new String[a.length()];
    for (int i = 0; i < list.length; i++) {
      JSONObject j = a.optJSONObject(list.length - 1 - i);
      String t = j.optString("out");
      list[i] =
          (j.optBoolean("star") ? "★ " : "")
              + android.text.format.DateFormat.format("MM-dd HH:mm", j.optLong("time"))
              + "  "
              + t.substring(0, Math.min(26, t.length()));
    }
    AlertDialog.Builder b =
        new AlertDialog.Builder(this).setTitle("历史 · " + (opt("keep") ? "仅保存在手机" : "未开启保存"));
    if (list.length == 0) b.setMessage("没有记录。可在设置中开启文字历史。");
    else
      b.setItems(
          list,
          (d, i) -> {
            int index = list.length - 1 - i;
            JSONObject j = a.optJSONObject(index);
            new AlertDialog.Builder(this)
                .setTitle(
                    j.optString("out").substring(0, Math.min(18, j.optString("out").length())))
                .setItems(
                    new String[] {
                      "载入结果", "载入原文", "重新输入电脑", j.optBoolean("star") ? "取消收藏" : "收藏", "删除"
                    },
                    (x, k) -> {
                      if (k <= 2) {
                        original = j.optString("raw");
                        text.setText(k == 1 ? original : j.optString("out"));
                        if (k == 2) send("paste");
                      } else {
                        try {
                          if (k == 4) a.remove(index);
                          else j.put("star", !j.optBoolean("star"));
                          store(a);
                        } catch (Exception ignored) {
                        }
                        history();
                      }
                    })
                .show();
          });
    b.setNegativeButton("关闭", null)
        .setNeutralButton("清空", (d, i) -> confirm("清空全部历史和收藏？", () -> store(new JSONArray())))
        .show();
  }

  String[] rem = {
    "复制选区", "粘贴", "全选", "撤销", "重做", "查找", "保存", "上个标签", "下个标签", "截图", "音量＋", "音量－", "静音", "播放 / 暂停",
    "切换窗口", "锁定电脑"
  };
  String[] ops = {
    "copy", "paste", "select", "undo", "redo", "find", "save", "prev", "next", "screen", "louder",
    "softer", "mute", "play", "switch", "lock"
  };

  void remote() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(1);
    ScrollView wrap = new ScrollView(this);
    wrap.addView(l);
    wrap.setBackgroundColor(bg);
    for (int i = 0; i < 18; i += 2) {
      LinearLayout r = new LinearLayout(this);
      l.addView(r);
      for (int j = i; j < i + 2; j++) {
        final int n = j;
        boolean fav = n < 2;
        int id = fav ? prefs.getInt("fav" + n, n) : n - 2;
        Button v =
            btn(
                r,
                (fav ? "★ " : "") + rem[id],
                () -> {
                  Runnable run =
                      () ->
                          job(
                              "正在执行…",
                              () -> {
                                call("remote", ops[id].getBytes(UTF_8));
                                ui(
                                    () ->
                                        Toast.makeText(this, "已发送 · " + rem[id], Toast.LENGTH_SHORT)
                                            .show());
                              });
                  if ("paste undo redo save lock".contains(ops[id])) confirm(rem[id] + "？", run);
                  else run.run();
                });
        if (fav)
          v.setOnLongClickListener(
              x -> {
                new AlertDialog.Builder(this)
                    .setTitle("设为常用快捷键")
                    .setItems(
                        rem,
                        (d, k) -> {
                          prefs.edit().putInt("fav" + n, k).apply();
                          say("下次打开遥控时生效");
                        })
                    .show();
                return true;
              });
      }
    }
    new AlertDialog.Builder(this)
        .setTitle("电脑遥控 · 长按星标可更改")
        .setView(wrap)
        .setNegativeButton("关闭", null)
        .show();
  }

  String check(String label, String k) {
    return (opt(k) ? "✓  " : "○  ") + label;
  }

  void settings() {
    new AlertDialog.Builder(this)
        .setTitle("随声输入  2.0")
        .setItems(
            new String[] {
              check("深色模式", "dark"),
              check("保存文字历史", "keep"),
              "自动清理 · " + prefs.getInt("days", 7) + " 天",
              check("语音指令", "commands"),
              "指令用法",
              "悬浮快捷球 · " + (bubble == null ? "开启" : "关闭"),
              "检查更新",
              "重新配对"
            },
            (d, i) -> {
              if (i == 0) {
                draft = text.getText().toString();
                prefs.edit().putBoolean("dark", !opt("dark")).apply();
                home();
              }
              if (i == 1) {
                prefs.edit().putBoolean("keep", !opt("keep")).apply();
                say(opt("keep") ? "开始保存新记录 · 仅文字" : "不再保存新记录");
              }
              if (i == 2)
                new AlertDialog.Builder(this)
                    .setTitle("打开应用时清理，收藏除外")
                    .setItems(
                        new String[] {"1 天", "7 天", "30 天"},
                        (z, k) -> {
                          prefs.edit().putInt("days", new int[] {1, 7, 30}[k]).apply();
                          records();
                        })
                    .show();
              if (i == 3) {
                if (opt("commands")) {
                  prefs.edit().putBoolean("commands", false).apply();
                  say("语音指令已关闭");
                } else
                  confirm(
                      "暂停期间会继续录音并在电脑识别继续指令。要彻底停止录音请点结束。开启语音指令？",
                      () -> {
                        prefs.edit().putBoolean("commands", true).apply();
                        say("语音指令已开启");
                      });
              }
              if (i == 4)
                new AlertDialog.Builder(this)
                    .setMessage(
                        "开启后，单独说一句并停顿：随声，换行 / 删除上一句 / 暂停 / 继续 / 撤销 / 复制 / 发送。\n"
                            + "发送会结束听写并要求确认。暂停时仍会监听。")
                    .setPositiveButton("知道了", null)
                    .show();
              if (i == 5) bubble();
              if (i == 6)
                job(
                    "正在检查电脑端版本…",
                    () -> {
                      JSONObject j = call("version", new byte[0]);
                      if (j.getInt("code") <= 2) say("已是电脑提供的最新版");
                      else ui(() -> confirm("安装电脑提供的新版本？", this::upgrade));
                    });
              if (i == 7)
                confirm(
                    "清除手机的配对令牌？",
                    () -> {
                      prefs.edit().remove("token").apply();
                      home();
                    });
            })
        .show();
  }

  TextView bubble;

  void bubble() {
    WindowManager wm = getWindowManager();
    if (bubble != null) {
      wm.removeView(bubble);
      bubble = null;
      return;
    }
    if (!Settings.canDrawOverlays(this)) {
      say("授权后回到设置再次开启快捷球");
      try {
        startActivity(
            new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())));
      } catch (Exception e) {
        say("请在系统设置中允许悬浮窗");
      }
      return;
    }
    TextView v = new TextView(this);
    v.setText("随声");
    v.setGravity(17);
    color(v, green, -1);
    WindowManager.LayoutParams p =
        new WindowManager.LayoutParams(
            dp(56),
            dp(52),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT);
    p.gravity = Gravity.TOP | Gravity.LEFT;
    p.x = dp(12);
    p.y = dp(180);
    v.setOnTouchListener(
        new View.OnTouchListener() {
          float x, y;
          int a, b;

          public boolean onTouch(View w, MotionEvent e) {
            if (e.getAction() == 0) {
              x = e.getRawX();
              y = e.getRawY();
              a = p.x;
              b = p.y;
            }
            if (e.getAction() == 2) {
              p.x = a + (int) (e.getRawX() - x);
              p.y = b + (int) (e.getRawY() - y);
              wm.updateViewLayout(v, p);
            }
            if (e.getAction() == 1 && Math.hypot(e.getRawX() - x, e.getRawY() - y) < dp(8)) {
              if (foreground) toggle();
              else {
                openFromBubble = true;
                startActivity(
                    new Intent(Main.this, Main.class)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
              }
            }
            return true;
          }
        });
    try {
      wm.addView(v, p);
      bubble = v;
    } catch (Exception e) {
      say("系统拒绝了悬浮窗");
    }
  }

  boolean openFromBubble;
  Runnable reconnect =
      new Runnable() {
        public void run() {
          if (foreground && offline && !busy && session == null && prefs.contains("token")) {
            queue.execute(
                () -> {
                  try {
                    call("ping", new byte[0]);
                    ui(
                        () -> {
                          if (session == null) say("●  已恢复连接");
                        });
                  } catch (Exception ignored) {
                  }
                });
          }
          loop.postDelayed(this, 6000);
        }
      };

  void upgrade() {
    if (!getPackageManager().canRequestPackageInstalls()) {
      say("授权后请再点检查更新");
      startActivity(
          new Intent(
              Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
              Uri.parse("package:" + getPackageName())));
      return;
    }
    job(
        "下载中…",
        () -> {
          byte[] apk = android.util.Base64.decode(call("upgrade", new byte[0]).getString("apk"), 0);
          File f = new File(getCacheDir(), "update.apk");
          try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(apk);
          }
          android.content.pm.PackageInfo info =
              getPackageManager().getPackageArchiveInfo(f.getPath(), 64);
          if (info == null
              || !getPackageName().equals(info.packageName)
              || info.versionCode <= 2
              || !Arrays.equals(
                  info.signatures,
                  getPackageManager().getPackageInfo(getPackageName(), 64).signatures))
            throw new Exception("安装包版本或签名不匹配");
          ui(
              () -> {
                try {
                  startActivity(
                      new Intent(Intent.ACTION_VIEW)
                          .setDataAndType(
                              Uri.parse("content://" + getPackageName() + ".update/update.apk"),
                              "application/vnd.android.package-archive")
                          .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                } catch (Exception e) {
                  say("系统未提供安装器");
                }
              });
        });
  }

  public static class Update extends ContentProvider {
    public boolean onCreate() {
      return true;
    }

    public String getType(Uri u) {
      return "application/vnd.android.package-archive";
    }

    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
      if (!mode.equals("r") || !"/update.apk".equals(u.getPath()))
        throw new FileNotFoundException();
      return ParcelFileDescriptor.open(
          new File(getContext().getCacheDir(), "update.apk"), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    public android.database.Cursor query(Uri u, String[] p, String s, String[] a, String o) {
      android.database.MatrixCursor c =
          new android.database.MatrixCursor(new String[] {"_display_name", "_size"});
      c.addRow(
          new Object[] {"update.apk", new File(getContext().getCacheDir(), "update.apk").length()});
      return c;
    }

    public Uri insert(Uri u, ContentValues v) {
      return null;
    }

    public int update(Uri u, ContentValues v, String s, String[] a) {
      return 0;
    }

    public int delete(Uri u, String s, String[] a) {
      return 0;
    }
  }

  JSONObject call(String path, byte[] body) throws Exception {
    if (ssl == null) {
      KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
      ks.load(null, null);
      try (InputStream in = getResources().openRawResource(R.raw.desktop)) {
        ks.setCertificateEntry(
            "desktop", CertificateFactory.getInstance("X.509").generateCertificate(in));
      }
      TrustManagerFactory tm =
          TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
      tm.init(ks);
      SSLContext context = SSLContext.getInstance("TLS");
      context.init(null, tm.getTrustManagers(), null);
      ssl = context.getSocketFactory();
    }
    HttpsURLConnection c = (HttpsURLConnection) new URL(base + "/" + path).openConnection();
    try {
      c.setSSLSocketFactory(ssl);
      c.setInstanceFollowRedirects(false);
      c.setConnectTimeout(6000);
      c.setReadTimeout(90000);
      c.setDoOutput(true);
      c.setRequestMethod("POST");
      c.setRequestProperty("Origin", base);
      c.setRequestProperty("Authorization", "Bearer " + prefs.getString("token", ""));
      c.setRequestProperty("Content-Type", "application/octet-stream");
      c.setFixedLengthStreamingMode(body.length);
      try (OutputStream o = c.getOutputStream()) {
        o.write(body);
      }
      try (BufferedReader r =
          new BufferedReader(new InputStreamReader(c.getInputStream(), UTF_8))) {
        JSONObject j = new JSONObject(r.readLine());
        offline = false;
        if (j.has("error")) throw new Exception(j.getString("error"));
        if (j.optBoolean("pair")) throw new Exception("配对已失效，请重新配对");
        return j;
      }
    } catch (IOException e) {
      offline = true;
      throw e;
    } finally {
      c.disconnect();
    }
  }

  protected void onPause() {
    foreground = false;
    if (session != null) {
      session.background = true;
      stop(false);
    }
    super.onPause();
  }

  protected void onResume() {
    super.onResume();
    foreground = true;
    records();
    if (openFromBubble) {
      openFromBubble = false;
      loop.postDelayed(
          () -> {
            if (foreground && session == null && prefs.contains("token")) start();
          },
          250);
    }
  }

  protected void onDestroy() {
    if (session != null) stop(true);
    if (bubble != null) bubble();
    loop.removeCallbacksAndMessages(null);
    queue.shutdownNow();
    super.onDestroy();
  }

  public void onRequestPermissionsResult(int c, String[] p, int[] g) {
    super.onRequestPermissionsResult(c, p, g);
    say(g.length > 0 && g[0] == 0 ? "已允许，请重新点击录音" : "请在应用权限中允许录音");
  }
}
