package cn.study.offline

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.*
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.theme.*

class MainActivity: ComponentActivity() {
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState);enableEdgeToEdge()
  window.isNavigationBarContrastEnforced=false;window.isStatusBarContrastEnforced=false
  val store=PlanStore.get(applicationContext)
  setContent {
   val night=isSystemInDarkTheme()
   SideEffect{WindowCompat.getInsetsController(window,window.decorView).apply{isAppearanceLightStatusBars=!night;isAppearanceLightNavigationBars=!night}}
   val colors=if(night)darkColorScheme(primary=Color(0xFF85DFD1),background=Color(0xFF0B1822),surface=Color(0xFF14252E),onBackground=Color(0xFFF1F4F5),onSurface=Color(0xFFF1F4F5))
    else lightColorScheme(primary=Color(0xFF006259),background=Color(0xFFF7FAFA),surface=Color(0xFFF4F8F8),onBackground=Color(0xFF152F38),onSurface=Color(0xFF152F38))
   MiuixTheme(colors=colors){Planner(store,this)}
  }
 }
}
private val mimeX="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
@Composable private fun Planner(s:PlanStore,a:MainActivity){
 val scope=rememberCoroutineScope();val backdrop=rememberLayerBackdrop()
 var ready by remember{mutableStateOf(false)};var busy by remember{mutableStateOf("")};var error by remember{mutableStateOf("")};var revision by remember{mutableIntStateOf(0)}
 var page by rememberSaveable{mutableIntStateOf(0)};var route by rememberSaveable{mutableStateOf("")};var module by rememberSaveable{mutableStateOf("")}
 var taskId by rememberSaveable{mutableStateOf("")};var draft by rememberSaveable{mutableStateOf("")};var status by rememberSaveable{mutableStateOf(states[0])}
 var date by rememberSaveable{mutableStateOf(LocalDate.now().toString())};var week by rememberSaveable{mutableStateOf(false)}
 var subject by rememberSaveable{mutableStateOf("")};var stage by rememberSaveable{mutableStateOf("")};var modal by rememberSaveable{mutableStateOf("")}
 var batch by remember{mutableStateOf<List<Task>>(emptyList())};var candidate by remember{mutableStateOf<PlanStore.Candidate?>(null)}
 val d=LocalDate.parse(date);val w=if(ready)s.book else null
 val active=remember(w,revision){w?.tasks?.filter{it.active(s.gates)}.orEmpty()};val selected=remember(active,subject,stage){active.filter{(subject.isEmpty()||it.subject==subject)&&(stage.isEmpty()||it.stage==stage)}}
 val ts=remember(selected,date){selected.filter{it.date==date}}
 val task=remember(w,taskId){w?.tasks?.firstOrNull{it.id==taskId}}
 fun notice(t:String){Toast.makeText(a,t,Toast.LENGTH_SHORT).show()}
 fun job(label:String,fn:suspend ()->Unit){if(busy.isNotEmpty())return;busy=label;scope.launch{try{fn();revision++}catch(e:Exception){error=e.localizedMessage?:"无法完成操作"}catch(_:OutOfMemoryError){error="内存不足，原工作簿已保留"}finally{busy=""}}}
 LaunchedEffect(Unit){busy="打开计划";try{withContext(Dispatchers.IO){s.open()};if(s.demo&&date==LocalDate.now().toString())date=s.book.dates.first();ready=true;revision++}catch(e:Exception){error=e.localizedMessage?:"无法打开计划"}catch(_:OutOfMemoryError){error="内存不足，原工作簿已保留"}finally{busy=""}}
 val load=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->if(u!=null)job("核验工作簿"){candidate=withContext(Dispatchers.IO){s.candidate(u)}}}
 val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mimeX)){u->if(u!=null)job("导出 Excel"){withContext(Dispatchers.IO){s.sendXlsx(u)};notice("Excel 已导出")}}
 fun open(t:Task){taskId=t.id;val r=s.rec(t);status=r.status;draft=r.note;batch=emptyList();modal=""}
 fun back(){if(task!=null){val r=s.rec(task);if(draft!=r.note||status!=r.status)modal="discard" else taskId=""}else if(route=="module")route="whole" else route=""}
 BackHandler(enabled=modal.isEmpty()&&candidate==null&&error.isEmpty()&&(route.isNotEmpty()||task!=null)){back()}
 val nav=remember{listOf(GlassNavigationItem(Marks.plan,label="计划"),GlassNavigationItem(Marks.progress,label="进度"),GlassNavigationItem(Marks.settings,label="设置"))}
 val title=when{task!=null->"任务记录";page==0->"逐日计划";page==2->"设置";route=="whole"->"全计划";route=="module"->module;route=="history"->"打卡与笔记";route=="legacy"->"算法原记录";route=="milestones"->"其他节点";else->"学习进度"}
 val homeModes=page==0&&task==null&&ready
 val measure=rememberTextMeasurer();val den=LocalDensity.current
 val labelStyles=listOf(MiuixTheme.textStyles.subtitle,MiuixTheme.textStyles.body2)
 val metrics=labelStyles.flatMap{sty->listOf("日","周").map{text->measure.measure(text=text,style=sty,softWrap=false,maxLines=1).size}}
 // Official track: two 3dp rims, 8dp gap, and two 32dp horizontal label insets.
 // The extra few dp cover rounding and glyph overhang, even at the largest system font.
 val modeW=maxOf(124.dp,with(den){82.dp+metrics.maxOf{it.width}.toDp()*2})
 val modeH=maxOf(40.dp,with(den){12.dp+metrics.maxOf{it.height}.toDp()})
 val splitModes=homeModes && LocalConfiguration.current.screenWidthDp.dp-2*(modeW+12.dp)<with(den){24.sp.toDp()*4+4.dp}
 val modeSwitch:@Composable ()->Unit={GlassSegmentedTabRow(tabs=listOf("日","周"),selectedIndex=if(week)1 else 0,onSelect={week=it==1},backdrop=backdrop,modifier=Modifier.width(modeW),height=modeH)}
 val list=key(page,route,taskId,week){rememberLazyListState()}
 Scaffold(containerColor=C.background,
  topBar={
   GlassTopAppBar(title=title,isContentScrolled=true,expandable=false,progressiveBlur=true,backdrop=backdrop,
    navigationIcon={
     if(task!=null||route.isNotEmpty())GlassIconButton(onClick={back()}){Glyph(Marks.left,"返回")}
     else if(page==0&&ready)GlassIconButton(onClick={modal="filter"}){Glyph(Marks.filter,if(subject.isBlank()&&stage.isBlank())"筛选" else "筛选已启用",color=if(subject.isNotBlank()||stage.isNotBlank())accent else titleInk)}
    },
    actions={
     if(homeModes&&!splitModes)modeSwitch()
     if(page==2 && ready)GlassIconButton(onClick={modal="file"}){Glyph(Marks.file,"工作簿")}
    },bottomContent={if(splitModes)Box(Modifier.fillMaxWidth().padding(bottom=4.dp),contentAlignment=Alignment.Center){modeSwitch()}})
  },
  bottomBar={if(task==null&&ready)Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){GlassNavigationBar(items=nav,selectedIndex=page,onSelect={page=it;route="";modal=""},backdrop=backdrop,modifier=Modifier.widthIn(max=370.dp).padding(horizontal=20.dp),selectedColor=accent,unselectedColor=titleInk)}}
 ){padding->
  val direction=LocalLayoutDirection.current
  Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(C.background)){
   Atmosphere()
   if(!ready){Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Small(if(error.isEmpty())"正在打开计划…" else "无法打开计划")}}
   else if(w!=null){
    LazyColumn(state=list,modifier=Modifier.fillMaxSize().imePadding(),contentPadding=PaddingValues(start=padding.calculateStartPadding(direction)+21.dp,end=padding.calculateEndPadding(direction)+21.dp,top=padding.calculateTopPadding()+4.dp,bottom=padding.calculateBottomPadding()+16.dp)){
     if(busy.isNotEmpty()&&busy!="保存结果"&&busy!="保存记录")item{Small(busy+"…",Modifier.padding(vertical=4.dp))}
     if(task!=null){
      item{Small(task.date+" · "+task.subject+" · "+timeLabel(task.minutes));Spacer(Modifier.height(8.dp));H(task.source.ifBlank{task.action},sz=21);Spacer(Modifier.height(8.dp));Small(task.stage);Spacer(Modifier.height(10.dp));if(task.action.isNotBlank()&&task.action!=task.source)Plain(task.action);Spacer(Modifier.height(12.dp));Rule()}
      if(task.url.isNotBlank())item{val u=runCatching{Uri.parse(task.url)}.getOrNull();if(u!=null&&u.scheme in listOf("https","http")&&!u.host.isNullOrBlank())LinkRow("打开资料",u.host.orEmpty()){try{a.startActivity(Intent(Intent.ACTION_VIEW,u))}catch(_:android.content.ActivityNotFoundException){error="没有可用浏览器"}}else Small(task.url)}
      item{Choices(states,status,{status=it});TextField(value=draft,onValueChange={if(it.length<=32767)draft=it},label="笔记",modifier=Modifier.fillMaxWidth(),minLines=3,maxLines=10);Spacer(Modifier.height(12.dp));GButton("保存",true){job("保存记录"){withContext(Dispatchers.IO){s.edit(task.id,status,draft)};taskId="";notice("记录已保存")}}}
     }else if(page==0){
      item{DateStrip(d,week,{n->date=d.plusDays(n*(if(week)7L else 1L)).toString()},{modal="calendar"})}
      if(subject.isNotEmpty()||stage.isNotEmpty())item{Row(Modifier.fillMaxWidth().clickable{modal="filter"}.padding(vertical=5.dp)){Small(listOf(subject,stage).filter{it.isNotEmpty()}.joinToString(" · "))}}
      if(week)item{WeekGrid(d,selected,{day->date=day.toString();week=false},{group->if(group.size==1)open(group[0])else{batch=group;modal="batch"}})}
      else{
       if(ts.isEmpty())item{Spacer(Modifier.height(22.dp));H("当天没有任务");if(w.dates.isNotEmpty())LinkRow("最近的计划日"){date=w.dates.minByOrNull{k->kotlin.math.abs(ChronoUnit.DAYS.between(d,LocalDate.parse(k)))}?:date;subject="";stage=""}}
       else item{Small("${ts.size} 项 · ${timeLabel(ts.sumOf{it.minutes})}",Modifier.padding(vertical=6.dp));Rule()}
       items(ts,key={it.id}){t->val r=s.rec(t);TaskLine(t,r,{open(t)}){job("保存记录"){withContext(Dispatchers.IO){s.edit(t.id,if(r.status=="已完成")"未开始" else "已完成",r.note)}}}}
      }
     }else if(page==1){
      when(route){
       "whole"->for((name,group) in active.groupBy{it.subject})item{ProgressLine(name,group,s){module=name;route="module"}}
       "module"->for((name,group) in active.filter{it.subject==module}.groupBy{it.stage})item{ProgressLine(name,group,s)}
       "history"->{val recorded=w.tasks.filter{val e=s.rec(it);e.status!=states[0]||e.note.isNotEmpty()}
        if(recorded.isEmpty()&&s.archived.isEmpty())item{Small("暂无记录",Modifier.padding(vertical=18.dp))}
        items(recorded,key={it.id}){t->val e=s.rec(t);Column(Modifier.fillMaxWidth().clickable{open(t)}.padding(vertical=10.dp)){Small(t.date+" · "+t.subject+" · "+e.status+(if(t.active(s.gates))"" else " · 历史分支"));H(t.source.ifBlank{t.action},sz=15);if(e.note.isNotBlank())Plain(e.note)};Rule()}
        for((id,e) in s.archived)item{Column(Modifier.padding(vertical=10.dp)){Small("已归档 · "+id);Plain(e.status);if(e.note.isNotBlank())Plain(e.note)};Rule()}
       }
       "legacy"->items(w.history){row->Plain(row.filter{it.isNotBlank()}.joinToString(" · "),Modifier.padding(vertical=9.dp));Rule()}
       "milestones"->items(w.nodes.filter{it.gate.isBlank()}.sortedBy{it.date}){n->Row(Modifier.fillMaxWidth().heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically){H(n.name,Modifier.weight(1f),15);Small(n.date,Modifier.semantics{contentDescription=n.date+"，"+n.dateKind})};Rule()}
       else->{item{ProgressLine("全计划",active,s){route="whole"}};item{LinkRow("打卡与笔记"){route="history"}};item{LinkRow("算法原记录",w.history.size.toString()){route="legacy"}};item{LinkRow("其他节点"){route="milestones"}}}
      }
     }else{
      items(w.nodes.filter{it.gate.isNotBlank()}.sortedBy{it.date},key={it.id}){n->ResultLine(n,s.dated[n.id]?:"待定"){v->if(v!=(s.dated[n.id]?:"待定"))job("保存结果"){withContext(Dispatchers.IO){s.setResult(n,v)}}}}
     }
    }
   }
  }
  CalendarModal(modal=="calendar",backdrop,d,{modal=""}){date=it.toString();modal=""}
  Modal(modal=="file","工作簿",backdrop,{modal=""}){
   GButton("导入 Excel"){modal="";load.launch(arrayOf(mimeX,"application/octet-stream"))}
   GButton("导出 Excel",true){modal="";save.launch("逐日学习_"+LocalDate.now()+".xlsx")}
  }
  Modal(modal=="filter","筛选",backdrop,{modal=""}){
   H("学科",sz=15);ChoiceWrap(listOf("")+active.map{it.subject}.distinct(),subject,"全部"){subject=it;stage=""}
   H("阶段",sz=15);val range=if(week)d.monday()..d.monday().plusDays(6) else d..d
   val relevant=active.filter{(subject.isEmpty()||it.subject==subject)&&it.date>=range.start.toString()&&it.date<=range.endInclusive.toString()}.map{it.stage}.distinct()
   ChoiceWrap(listOf("")+(relevant+listOf(stage)).filter{it.isNotBlank()}.distinct(),stage,"全部"){stage=it}
   GButton("完成",true){modal=""}
  }
  Modal(modal=="batch","本日任务",backdrop,{modal=""}){batch.forEach{t->LinkRow(t.source.ifBlank{t.action},timeLabel(t.minutes)){open(t)}}}
  Modal(modal=="discard","放弃未保存的修改？",backdrop,{modal=""}){GButton("继续编辑",true){modal=""};GButton("放弃修改"){modal="";taskId=""}}
  val f=candidate
  if(f!=null)Modal(true,"导入计划？",backdrop,{candidate=null}){
   Plain("${f.w.tasks.size} 条任务 · ${f.conflicts} 条记录冲突 · ${f.removed} 条旧记录将归档")
   fun accept(file:Boolean){candidate=null;job("导入计划"){withContext(Dispatchers.IO){s.applyCandidate(f,file)};date=LocalDate.now().toString().coerceIn(f.w.dates.first(),f.w.dates.last());subject="";stage="";route="";taskId="";notice("计划已导入")}}
   if(f.conflicts>0){GButton("保留本机记录并导入",true){accept(false)};GButton("使用表内记录并导入"){accept(true)}}
   else GButton("导入",true){accept(false)}
   GButton("取消"){candidate=null}
  }
  if(error.isNotBlank())Modal(true,"操作失败",backdrop,{error=""}){Plain(error);GButton("关闭",true){error=""}}
 }
}
@Composable private fun ChoiceWrap(options:List<String>,current:String,all:String,select:(String)->Unit){
 FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
  options.forEach{v->val on=v==current
   Text(v.ifBlank{all},Modifier.clip(RoundedCornerShape(14.dp)).background(if(on)accent.copy(alpha=.16f) else secondaryInk.copy(alpha=.07f)).clickable(role=Role.RadioButton){select(v)}.semantics{selected=on}.padding(horizontal=11.dp,vertical=9.dp),fontSize=13.sp,lineHeight=19.sp,color=if(on)accent else titleInk,fontWeight=if(on)FontWeight.Bold else FontWeight.Normal)
  }
 }
}
