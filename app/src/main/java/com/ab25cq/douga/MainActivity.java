package com.ab25cq.douga;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.text.InputType;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final int OPEN=20,SAVE=21,ACCENT=0xff62e4cd,WHITE=0xfff2f5f8,MUTED=0xff9aa7b7;
    private Project project=new Project();
    private final ArrayDeque<String> undo=new ArrayDeque<>();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService frames=Executors.newSingleThreadExecutor();
    private VideoPreview preview;
    private SeekBar seek;
    private TextView position,info,hint,thumbnailLabel,exportStatus;
    private ImageView thumbnail;
    private LinearLayout layerList,editControls;
    private Button play,mute,save,donate;
    private ProgressBar exportProgress;
    private int selected=-1,thumbToken,loadToken;
    private boolean scrubbing,stopped,wasExporting;
    private String lastExportMessage="";
    private DonationBilling billing;
    private final Runnable tick=new Runnable(){public void run(){if(stopped)return;
        if(!project.uri.isEmpty()){long t=preview.position();if(!scrubbing){seek.setProgress((int)t);position.setText(getString(R.string.position_format,Project.time(t),Project.time(project.duration)));}play.setText(preview.isPlaying()?"Ⅱ 一時停止":"▶ 再生");}
        boolean running=ExportService.running;save.setEnabled(!running&&!project.uri.isEmpty());exportProgress.setVisibility(running?View.VISIBLE:View.GONE);
        if(running){exportProgress.setProgress(ExportService.percent);exportStatus.setText(getString(R.string.export_progress,ExportService.percent));wasExporting=true;}
        else if(wasExporting||!lastExportMessage.equals(ExportService.message)){wasExporting=false;lastExportMessage=ExportService.message;exportStatus.setText(ExportService.message);if(!ExportService.output.isEmpty())showExportResult();}
        main.postDelayed(this,100);
    }};
    @Override public void onCreate(Bundle state){super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);buildUi();billing=new DonationBilling(this,s->donate.setText(s));
        String draft=getPreferences(0).getString("project","");if(!draft.isEmpty())try{project=Project.parse(draft);if(!project.uri.isEmpty()){preview.load(project);refresh();requestThumbnail(project.start);}}catch(Exception e){toast("前の編集データを開けませんでした。動画を選び直してください。");}
    }
    private void buildUi(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xff10151c);root.setPadding(dp(16),0,dp(16),0);setContentView(root);
        root.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(dp(16)+bars.left,bars.top,dp(16)+bars.right,bars.bottom);return insets;});
        LinearLayout header=row();TextView title=label("簡単動画編集",22,WHITE);title.setTypeface(null,Typeface.BOLD);header.addView(title,new LinearLayout.LayoutParams(0,dp(58),1));Button help=button("使い方",this::help);header.addView(help);root.addView(header);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));LinearLayout content=column();scroll.addView(content);
        LinearLayout openRow=row();openRow.addView(button("＋ 動画を選ぶ",this::open),new LinearLayout.LayoutParams(0,dp(48),1));donate=button("♡ 寄付",()->billing.donate());openRow.addView(donate);content.addView(openRow);
        info=label("動画を選んで編集を始めましょう",12,MUTED);content.addView(info);
        preview=new VideoPreview(this);content.addView(preview,new LinearLayout.LayoutParams(-1,dp(240)));preview.listener=new VideoPreview.Listener(){
            public void ready(){refresh();}
            public void error(String s){toast(s);}
            public void placed(float x,float y,float w,float h){if(selected<0||selected>=project.layers.size())return;checkpoint();Project.Layer l=project.layers.get(selected);l.x=x;l.y=y;l.w=w;l.h=h;changed();}
        };
        hint=label("「縦・横を数字で指定」から位置を入力できます。",12,ACCENT);content.addView(hint);
        content.addView(button("縦・横を数字で指定",this::choosePosition),new LinearLayout.LayoutParams(-1,dp(48)));
        LinearLayout times=row();position=label("00:00.000  /  00:00.000",13,WHITE);times.addView(position,new LinearLayout.LayoutParams(0,dp(40),1));play=button("▶ 再生",()->preview.playPause());times.addView(play);content.addView(times);
        seek=new SeekBar(this);seek.setContentDescription("動画の再生位置");content.addView(seek,new LinearLayout.LayoutParams(-1,dp(40)));seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){scrubbing=true;preview.pause();}
            public void onStopTrackingTouch(SeekBar s){scrubbing=false;preview.seek(s.getProgress());requestThumbnail(s.getProgress());}
            public void onProgressChanged(SeekBar s,int value,boolean user){if(user){preview.seek(value);position.setText(getString(R.string.position_format,Project.time(value),Project.time(project.duration)));requestThumbnail(value);}}
        });
        LinearLayout thumbRow=row();thumbRow.setPadding(dp(8),dp(4),dp(8),dp(8));thumbRow.setBackground(box(0xff1a2330));thumbnail=new ImageView(this);thumbnail.setScaleType(ImageView.ScaleType.FIT_CENTER);thumbnail.setContentDescription("指定した時刻の動画サムネイル");thumbRow.addView(thumbnail,new LinearLayout.LayoutParams(dp(112),dp(64)));thumbnailLabel=label("シークすると、この位置の場面を表示します",12,MUTED);LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(0,-2,1);tl.leftMargin=dp(12);thumbRow.addView(thumbnailLabel,tl);content.addView(thumbRow);
        LinearLayout steps=row();for(int delta:new int[]{-5000,-1000,1000,5000})steps.addView(button((delta<0?"−":"＋")+Math.abs(delta/1000)+"秒",()->{long t=Math.max(0,Math.min(project.duration,preview.position()+delta));preview.pause();preview.seek(t);requestThumbnail(t);}),new LinearLayout.LayoutParams(0,dp(44),1));content.addView(steps);
        editControls=column();content.addView(editControls);
        section(editControls,"EDIT  /  編集ツール");
        LinearLayout tools=row();tools.addView(button("T テロップ",()->addLayer("text")),new LinearLayout.LayoutParams(0,dp(48),1));tools.addView(button("▦ モザイク",()->addLayer("mosaic")),new LinearLayout.LayoutParams(0,dp(48),1));editControls.addView(tools);
        LinearLayout tools2=row();tools2.addView(button("◉ ぼかし",()->addLayer("blur")),new LinearLayout.LayoutParams(0,dp(48),1));tools2.addView(button("■ 塗りつぶし",()->addLayer("solid")),new LinearLayout.LayoutParams(0,dp(48),1));editControls.addView(tools2);
        LinearLayout tools3=row();tools3.addView(button("✂ 切り出し",this::trim),new LinearLayout.LayoutParams(0,dp(48),1));mute=button("♪ 音声あり",()->{if(!loaded())return;checkpoint();project.mute=!project.mute;changed();});tools3.addView(mute,new LinearLayout.LayoutParams(0,dp(48),1));editControls.addView(tools3);
        LinearLayout tools4=row();tools4.addView(button("↻ 回転",this::rotate),new LinearLayout.LayoutParams(0,dp(44),1));tools4.addView(button("☀ 明るさ",this::brightness),new LinearLayout.LayoutParams(0,dp(44),1));tools4.addView(button("↶ 戻す",this::undo),new LinearLayout.LayoutParams(0,dp(44),1));editControls.addView(tools4);
        section(editControls,"LAYERS  /  テロップ・隠す範囲");layerList=column();editControls.addView(layerList);
        content.addView(label("編集内容は自動保存されます。元の動画は変更しません。",11,MUTED));
        exportProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);exportProgress.setMax(100);exportProgress.setVisibility(View.GONE);root.addView(exportProgress);
        exportStatus=label("",12,MUTED);root.addView(exportStatus);exportStatus.setOnClickListener(v->{if(ExportService.running)new AlertDialog.Builder(this).setMessage("書き出しを中止しますか？").setNegativeButton("続ける",null).setPositiveButton("中止",(d,w)->ExportService.cancel=true).show();else if(!ExportService.output.isEmpty())showExportResult();});
        save=button("MP4を書き出す  ↗",this::saveVideo);save.setTextColor(0xff10151c);save.setBackground(box(ACCENT));LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-1,dp(52));sl.topMargin=dp(8);sl.bottomMargin=dp(10);root.addView(save,sl);refresh();
    }
    private void open(){if(ExportService.running){toast("書き出し完了後に動画を選んでください。");return;}Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(intent,OPEN);}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();
        if(request==OPEN){try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}load(uri);}
        else if(request==SAVE){if(ExportService.running)return;Intent i=new Intent(this,ExportService.class).putExtra("project",project.json().toString()).putExtra("output",uri.toString());try{startForegroundService(i);wasExporting=true;save.setEnabled(false);}catch(Exception e){toast("書き出しを開始できません："+e.getMessage());}}
    }
    private void load(Uri uri){preview.pause();info.setText("動画を読み込んでいます…");int token=++loadToken;frames.execute(()->{try(MediaMetadataRetriever m=new MediaMetadataRetriever()){m.setDataSource(this,uri);Project p=new Project();p.uri=uri.toString();p.duration=Long.parseLong(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));p.end=p.duration;
        p.width=Integer.parseInt(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));p.height=Integer.parseInt(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));String r=m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);p.sourceRotation=r==null?0:Integer.parseInt(r);
        if(p.duration<100||p.duration>Integer.MAX_VALUE||p.width<1||p.height<1)throw new IllegalArgumentException("対応できない動画サイズまたは長さです");
        String color=m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER);if("6".equals(color)||"7".equals(color))throw new IllegalArgumentException("HDR動画はSDRに変換してから読み込んでください");
        main.post(()->{if(token!=loadToken||isFinishing()||isDestroyed())return;project=p;selected=-1;undo.clear();preview.load(p);changed();requestThumbnail(0);});
    }catch(Exception e){main.post(()->{refresh();toast("動画を開けません："+e.getMessage());});}});}
    private void saveVideo(){if(!loaded()||ExportService.running)return;preview.pause();if(checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED&&!getPreferences(0).getBoolean("notificationsAsked",false)){getPreferences(0).edit().putBoolean("notificationsAsked",true).apply();requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},22);return;}preview.select(-1);Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("video/mp4").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"簡単動画編集_"+new java.text.SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(new Date())+".mp4");startActivityForResult(i,SAVE);}
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){super.onRequestPermissionsResult(code,permissions,results);if(code==22)saveVideo();}
    private void showExportResult(){new AlertDialog.Builder(this).setTitle("書き出し完了").setMessage("編集済みのMP4を保存しました。再生して内容を確認できます。").setNegativeButton("閉じる",null).setPositiveButton("動画を再生",(d,w)->{try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(ExportService.output),"video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(ActivityNotFoundException e){toast("動画プレーヤーが見つかりません。");}}).show();}
    private boolean loaded(){if(project.uri.isEmpty()){toast("先に動画を選んでください。");return false;}return true;}
    private void checkpoint(){undo.addLast(project.json().toString());while(undo.size()>30)undo.removeFirst();}
    private void undo(){if(undo.isEmpty()){toast("戻せる操作がありません。");return;}try{project=Project.parse(undo.removeLast());selected=-1;changed();}catch(Exception ignored){}}
    private void changed(){preview.update(project);preview.select(selected);getPreferences(0).edit().putString("project",project.json().toString()).apply();refresh();}
    private void refresh(){if(info==null)return;boolean has=!project.uri.isEmpty();if(save!=null)save.setEnabled(has&&!ExportService.running);seek.setEnabled(has);play.setEnabled(has);if(!has)return;
        seek.setMax((int)project.duration);mute.setText(project.mute?"♫ 消音中":"♪ 音声あり");info.setText(getString(R.string.video_info,project.width,project.height,Project.time(project.duration),Project.time(project.start),Project.time(project.end)));
        hint.setText(selected>=0?"「縦・横を数字で指定」で選択中の位置を入力できます":"テロップ・隠す範囲を追加すると、縦・横の数値を入力できます");
        layerList.removeAllViews();if(project.layers.isEmpty())layerList.addView(label("まだありません。上のツールから追加できます。",12,MUTED));
        for(int i=0;i<project.layers.size();i++){final int index=i;Project.Layer l=project.layers.get(i);LinearLayout row=row();Button item=button((i==selected?"● ":"")+kindName(l.kind)+(l.kind.equals("text")?"："+l.text:"")+"\n"+Project.time(l.start)+" → "+Project.time(l.end),()->{selected=index;preview.select(index);preview.pause();preview.seek(l.start);requestThumbnail(l.start);refresh();});item.setTextSize(12);item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);row.addView(item,new LinearLayout.LayoutParams(0,dp(60),1));row.addView(button("位置",()->positionDialog(index)));row.addView(button("設定",()->layerDialog(index)));layerList.addView(row);}
    }
    private String kindName(String s){return s.equals("text")?"テロップ":s.equals("mosaic")?"モザイク":s.equals("blur")?"ぼかし":"塗りつぶし";}
    private void addLayer(String kind){if(!loaded())return;long count=project.layers.stream().filter(l->l.kind.equals("text")==kind.equals("text")).count();if(count>=8){toast("テロップ・隠す範囲は、それぞれ8個まで追加できます。");return;}
        checkpoint();Project.Layer l=new Project.Layer();l.kind=kind;if(kind.equals("text")){l.start=Math.max(project.start,Math.min(preview.position(),project.end-100));l.end=Math.min(project.end,l.start+3000);}else{l.start=project.start;l.end=project.end;l.x=.3f;l.y=.3f;l.w=.4f;l.h=.35f;}
        project.layers.add(l);selected=project.layers.size()-1;preview.pause();preview.seek(l.start);changed();layerDialog(selected);
    }
    private void layerDialog(int index){if(index>=project.layers.size())return;Project.Layer original=project.layers.get(index),draft=original.copy();LinearLayout form=column();form.setPadding(dp(20),dp(8),dp(20),dp(8));
        EditText text=null;if(draft.kind.equals("text")){text=input(form,"テロップの文字（改行可）",draft.text,false);text.setSingleLine(false);text.setMinLines(2);}
        EditText from=input(form,"表示開始（秒 または 分:秒）",Project.time(draft.start),false),to=input(form,"表示終了（秒 または 分:秒）",Project.time(draft.end),false);
        EditText[] coordinates=positionInputs(form,draft);EditText x=coordinates[0],y=coordinates[1];
        EditText width=null,height=null,size=null;if(!draft.kind.equals("text")){width=input(form,"範囲の幅 %",String.format(Locale.US,"%.1f",draft.w*100),true);height=input(form,"範囲の高さ %",String.format(Locale.US,"%.1f",draft.h*100),true);}else size=input(form,"文字サイズ（映像の高さの %、2〜20）",String.format(Locale.US,"%.1f",draft.size*100),true);
        SeekBar strength=null;if(!draft.kind.equals("text")&&!draft.kind.equals("solid")){form.addView(label("強さ（右ほど強い）",12,MUTED));strength=new SeekBar(this);strength.setMax(90);strength.setProgress(Math.round(draft.strength*1000)-10);form.addView(strength);}
        if(draft.kind.equals("text")){LinearLayout colors=row();for(int c:new int[]{Color.WHITE,0xffffde59,0xff62e4cd,0xffff91ae}){Button b=button("●",()->draft.color=c);b.setTextColor(c);colors.addView(b,new LinearLayout.LayoutParams(0,dp(44),1));}form.addView(colors);}
        form.addView(label("縦・横は数字で入力できます。保存後に動画上でも調整できます。\n隠す範囲は固定です。動く対象は時間帯ごとに追加してください。",12,MUTED));
        ScrollView scroll=new ScrollView(this);scroll.addView(form);AlertDialog dialog=new AlertDialog.Builder(this).setTitle(kindName(draft.kind)+"の設定").setView(scroll).setNegativeButton("閉じる",null).setNeutralButton("削除",(d,w)->{checkpoint();project.layers.remove(index);selected=-1;changed();}).setPositiveButton("保存",null).create();
        EditText ft=text,fw=width,fh=height,fs=size;SeekBar st=strength;
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{draft.start=Project.parseTime(from.getText().toString());draft.end=Project.parseTime(to.getText().toString());if(draft.start>=draft.end||draft.end>project.duration)throw new IllegalArgumentException("開始 < 終了 ≤ 動画の長さ にしてください。");
            if(ft!=null){draft.text=ft.getText().toString();if(draft.text.isBlank()||draft.text.length()>500)throw new IllegalArgumentException("文字は1〜500文字にしてください。");draft.size=percent(fs,2,20);}else{draft.w=percent(fw,1,100);draft.h=percent(fh,1,100);}
            project.setLayerPosition(draft,pixel(x),pixel(y));if(st!=null)draft.strength=(st.getProgress()+10)/1000f;checkpoint();project.layers.set(index,draft);selected=index;preview.seek(draft.start);changed();dialog.dismiss();}catch(Exception e){toast(e instanceof NumberFormatException?"数値・時刻の形式を確認してください。":e.getMessage()==null?"入力を確認してください。":e.getMessage());}}));dialog.show();
    }
    private void choosePosition(){
        if(!loaded())return;
        if(project.layers.isEmpty()){toast("テロップ、モザイク、ぼかし、塗りつぶしを先に追加してください。");return;}
        if(selected>=0&&selected<project.layers.size()){positionDialog(selected);return;}
        String[] names=new String[project.layers.size()];
        for(int i=0;i<names.length;i++){Project.Layer l=project.layers.get(i);names[i]=(i+1)+". "+kindName(l.kind)+(l.kind.equals("text")?"："+l.text:"");}
        new AlertDialog.Builder(this).setTitle("位置を指定するものを選択").setItems(names,(d,which)->positionDialog(which)).setNegativeButton("閉じる",null).show();
    }
    private EditText[] positionInputs(LinearLayout form,Project.Layer layer){
        form.addView(label("位置を数字で入力（px）",15,ACCENT));
        form.addView(label("映像サイズ：横 "+project.displayWidth()+" × 縦 "+project.displayHeight()+" px\n左上が 横0・縦0。右へ進むと横、下へ進むと縦が増えます。",12,MUTED));
        EditText x=input(form,"横（X）・左からの位置（px）",String.format(Locale.US,"%.1f",layer.x*project.displayWidth()),true);
        EditText y=input(form,"縦（Y）・上からの位置（px）",String.format(Locale.US,"%.1f",layer.y*project.displayHeight()),true);
        x.setContentDescription("横の位置、左から、ピクセル単位");y.setContentDescription("縦の位置、上から、ピクセル単位");
        form.addView(label(layer.kind.equals("text")?"指定するのは文字の中央の位置です。端では画面内に収まるよう調整します。":"指定するのは隠す範囲の左上の位置です。幅・高さは「設定」で変更できます。",12,MUTED));
        return new EditText[]{x,y};
    }
    private float pixel(EditText input){
        try{float value=Float.parseFloat(input.getText().toString().trim());if(!Float.isFinite(value)||value<0)throw new NumberFormatException();return value;}
        catch(NumberFormatException e){input.setError("0以上の数値を入力してください。");input.requestFocus();throw new IllegalArgumentException("縦と横の位置を、0以上の数値で入力してください。");}
    }
    private void positionDialog(int index){
        if(index<0||index>=project.layers.size())return;
        selected=index;preview.pause();preview.select(index);refresh();
        Project.Layer draft=project.layers.get(index).copy();
        LinearLayout form=column();form.setPadding(dp(20),dp(8),dp(20),dp(8));EditText[] fields=positionInputs(form,draft);
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(kindName(draft.kind)+"：縦・横の位置").setView(scroll).setNegativeButton("閉じる",null).setPositiveButton("位置を反映",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{project.setLayerPosition(draft,pixel(fields[0]),pixel(fields[1]));checkpoint();project.layers.set(index,draft);preview.seek(draft.start);changed();requestThumbnail(draft.start);dialog.dismiss();}
            catch(IllegalArgumentException e){toast(e.getMessage());}
        }));dialog.show();
    }
    private float percent(EditText e,float min,float max){float v=Float.parseFloat(e.getText().toString());if(!Float.isFinite(v)||v<min||v>max)throw new IllegalArgumentException(min+"〜"+max+" の範囲で入力してください。");return v/100;}
    private void trim(){if(!loaded())return;LinearLayout form=column();form.setPadding(dp(20),0,dp(20),0);EditText from=input(form,"開始（秒 または 分:秒）",Project.time(project.start),false),to=input(form,"終了（秒 または 分:秒）",Project.time(project.end),false);LinearLayout buttons=row();buttons.addView(button("現在位置を開始に",()->from.setText(Project.time(preview.position()))),new LinearLayout.LayoutParams(0,dp(48),1));buttons.addView(button("現在位置を終了に",()->to.setText(Project.time(preview.position()))),new LinearLayout.LayoutParams(0,dp(48),1));form.addView(buttons);form.addView(label("この範囲だけをMP4に保存します。\nレイヤーの時刻は、元動画の時刻で指定します。",12,MUTED));
        AlertDialog d=new AlertDialog.Builder(this).setTitle("動画を切り出す").setView(form).setNegativeButton("閉じる",null).setNeutralButton("全体に戻す",(di,w)->{checkpoint();project.start=0;project.end=project.duration;changed();}).setPositiveButton("適用",null).create();d.setOnShowListener(di->d.getButton(-1).setOnClickListener(v->{try{long a=Project.parseTime(from.getText().toString()),b=Project.parseTime(to.getText().toString());if(a>=b||b>project.duration||b-a<100)throw new IllegalArgumentException();checkpoint();project.start=a;project.end=b;preview.pause();preview.seek(a);changed();d.dismiss();}catch(Exception e){toast("0秒〜動画の長さの範囲で、開始より終了を後にしてください（最短0.1秒）。");}}));d.show();}
    private void rotate(){if(!loaded())return;if(!project.layers.isEmpty())new AlertDialog.Builder(this).setMessage("映像を90度回転します。テロップ・隠す範囲の位置を回転後に確認してください。").setNegativeButton("閉じる",null).setPositiveButton("回転",(d,w)->applyRotate()).show();else applyRotate();}
    private void applyRotate(){checkpoint();project.rotation=(project.rotation+90)%360;changed();}
    private void brightness(){if(!loaded())return;LinearLayout form=column();form.setPadding(dp(24),0,dp(24),0);SeekBar s=new SeekBar(this);s.setMax(100);s.setProgress(Math.round(project.brightness*100)+50);form.addView(s);form.addView(label("暗く ←   50が元の明るさ   → 明るく",12,MUTED));new AlertDialog.Builder(this).setTitle("明るさ").setView(form).setNegativeButton("閉じる",null).setPositiveButton("適用",(d,w)->{checkpoint();project.brightness=(s.getProgress()-50)/100f;changed();}).show();}
    private void requestThumbnail(long time){if(project.uri.isEmpty())return;int token=++thumbToken;String uri=project.uri;thumbnailLabel.setText(getString(R.string.thumbnail_loading,Project.time(time)));main.postDelayed(()->{if(token!=thumbToken||stopped)return;frames.execute(()->{Bitmap b=null;try(MediaMetadataRetriever m=new MediaMetadataRetriever()){m.setDataSource(this,Uri.parse(uri));b=m.getScaledFrameAtTime(time*1000,MediaMetadataRetriever.OPTION_CLOSEST,320,180);}catch(Exception ignored){}Bitmap result=b;main.post(()->{if(token!=thumbToken||isDestroyed()){if(result!=null)result.recycle();return;}thumbnail.setImageBitmap(result);thumbnailLabel.setText(getString(R.string.thumbnail_result,Project.time(time),result==null?"この場面は取得できませんでした":"この位置の場面"));});});},100);}
    private void help(){new AlertDialog.Builder(this).setTitle("簡単動画編集の使い方").setMessage("1.「動画を選ぶ」で端末の動画を開きます。\n2. 再生バーを動かすと、その場面の小さい画像が表示されます。±1秒・±5秒でも移動できます。\n3. テロップを追加し、文字・表示時刻・サイズ・色を設定します。「縦・横を数字で指定」またはレイヤーの「位置」で、横（X）と縦（Y）をピクセル単位で入力します。左上が0・0です。\n4. モザイク・ぼかし・塗りつぶしを追加し、「位置」で縦・横を数字入力し、「設定」で幅・高さを指定できます。動画上のドラッグでも調整できます。個人情報を確実に隠す場合は塗りつぶしを使い、対象の動きに合わせて時間帯ごとに範囲を追加してください。自動追従や背景の復元には対応していません。\n5. 切り出し・消音・回転・明るさを設定できます。\n6.「MP4を書き出す」で保存先を選びます。書き出しは通知から中止できます。\n\n対応：SDR動画、最大1920pxでH.264に保存。音声はAAC/MP3を引き継ぎます。HDR・その他の音声形式は事前変換、または消音が必要です。\n\n編集は端末内で行います。Google Playの寄付は一回払いで、自動更新されません。").setPositiveButton("閉じる",null).show();}
    private void section(LinearLayout p,String s){TextView t=label(s,11,ACCENT);t.setLetterSpacing(.12f);t.setPadding(0,dp(18),0,dp(8));p.addView(t);}
    private EditText input(LinearLayout form,String title,String value,boolean number){form.addView(label(title,12,MUTED));EditText e=new EditText(this);e.setTextColor(WHITE);e.setTextSize(15);e.setSingleLine(true);if(number)e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);e.setText(value);form.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private TextView label(String text,int size,int color){TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(0,dp(5),0,dp(5));return t;}
    private Button button(String text,Runnable action){Button b=new Button(this);b.setText(text);b.setTextColor(WHITE);b.setTextSize(13);b.setAllCaps(false);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(10),0,dp(10),0);b.setOnClickListener(v->action.run());return b;}
    private GradientDrawable box(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(12));return d;}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    @Override protected void onResume(){super.onResume();stopped=false;preview.onResume();main.removeCallbacks(tick);main.post(tick);if(billing!=null)billing.refreshPurchases();}
    @Override protected void onPause(){stopped=true;main.removeCallbacks(tick);preview.onPause();super.onPause();}
    @Override protected void onDestroy(){thumbToken++;loadToken++;main.removeCallbacksAndMessages(null);frames.shutdownNow();preview.release();if(billing!=null)billing.close();super.onDestroy();}
}
