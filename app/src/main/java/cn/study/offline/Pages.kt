package cn.study.offline

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.Backdrop

internal fun LocalDate.monday()=minusDays((dayOfWeek.value-1).toLong())
private val today get()=LocalDate.now()
@Composable internal fun DateStrip(d:LocalDate,week:Boolean,move:(Int)->Unit,calendar:()->Unit){
 Row(Modifier.fillMaxWidth().heightIn(min=52.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
  IconHit(Marks.left,if(week)"上一周" else "前一天"){move(-1)}
  val start=d.monday();val end=start.plusDays(6)
  Row(Modifier.clip(CircleShape).clickable(role=Role.Button,onClick=calendar).heightIn(min=48.dp).padding(horizontal=6.dp),
      horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
   H(if(week)"${start.monthValue}月${start.dayOfMonth}日 – ${if(start.monthValue==end.monthValue)"" else "${end.monthValue}月"}${end.dayOfMonth}日"
     else "${d.monthValue}月${d.dayOfMonth}日",sz=22)
   if(!week)Small("周"+days[d.dayOfWeek.value-1]);Glyph(Marks.down,"选择日期",13.dp,secondaryInk)
  }
  IconHit(Marks.right,if(week)"下一周" else "后一天"){move(1)}
 }
}
@Composable internal fun CalendarModal(show:Boolean,b:Backdrop,d:LocalDate,close:()->Unit,select:(LocalDate)->Unit){
 var month by remember(d,show){mutableStateOf(YearMonth.from(d))};var chooseMonth by remember(show){mutableStateOf(false)}
 Modal(show,"选择日期",b,close){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
   IconHit(Marks.left,if(chooseMonth)"上一年" else "上个月"){month=if(chooseMonth)month.minusYears(1) else month.minusMonths(1)}
   Box(Modifier.heightIn(min=44.dp).clip(CircleShape).clickable{chooseMonth=!chooseMonth}.padding(horizontal=9.dp),contentAlignment=Alignment.Center){
    H(if(chooseMonth)"${month.year}年" else "${month.year}年${month.monthValue}月",sz=17)}
   IconHit(Marks.right,if(chooseMonth)"下一年" else "下个月"){month=if(chooseMonth)month.plusYears(1) else month.plusMonths(1)}
  }
  if(chooseMonth){repeat(3){r->Row(Modifier.fillMaxWidth()){repeat(4){c->val m=r*4+c+1
   Box(Modifier.weight(1f).heightIn(min=44.dp).clip(CircleShape).clickable{month=month.withMonth(m);chooseMonth=false},contentAlignment=Alignment.Center){Plain("${m}月")}}}}}
  else{
   Row(Modifier.fillMaxWidth()){days.forEach{Box(Modifier.weight(1f),contentAlignment=Alignment.Center){Small(it)}}}
   val start=month.atDay(1).monday();val count=(month.atEndOfMonth().toEpochDay()-start.toEpochDay()).toInt()/7+1
   repeat(count){row->Row(Modifier.fillMaxWidth()){repeat(7){col->val cell=start.plusDays((row*7+col).toLong())
    Box(Modifier.weight(1f).heightIn(min=38.dp).clip(CircleShape).background(if(cell==d)accent.copy(alpha=.17f) else Color.Transparent).clickable(role=Role.Button){select(cell)}.semantics{contentDescription=cell.toString()},contentAlignment=Alignment.Center){
     Text(cell.dayOfMonth.toString(),fontSize=15.sp,lineHeight=20.sp,color=if(cell==d)accent else if(cell.month==month.month)titleInk else secondaryInk.copy(alpha=.65f),fontWeight=if(cell==d)FontWeight.Bold else FontWeight.Normal)}
   }}}
  }
  GButton("今天"){select(today)}
 }
}
@Composable internal fun TaskLine(t:Task,e:Entry,open:()->Unit,check:()->Unit){
 Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=open).padding(vertical=13.dp),verticalAlignment=Alignment.Top){
  Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
   Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(7.dp).clip(CircleShape).background(tone(t.subject)));Spacer(Modifier.width(6.dp))
    Text(t.subject,fontSize=13.sp,lineHeight=18.sp,color=tone(t.subject),fontWeight=FontWeight.Bold);Spacer(Modifier.width(8.dp))
    Text(t.stage,fontSize=12.sp,lineHeight=18.sp,color=secondaryInk,maxLines=1,overflow=TextOverflow.Ellipsis)}
   Text(t.source.ifBlank{t.action},fontSize=16.sp,lineHeight=23.sp,fontWeight=FontWeight.SemiBold,color=titleInk,maxLines=3,overflow=TextOverflow.Ellipsis)
   if(t.source.isNotBlank() && t.action.isNotBlank() && t.source!=t.action)Text(t.action,fontSize=13.sp,lineHeight=19.sp,color=secondaryInk,maxLines=2,overflow=TextOverflow.Ellipsis)
   Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){Small(timeLabel(t.minutes));if(e.status=="进行中")Small("进行中");if(e.note.isNotBlank())Glyph(Marks.note,"有笔记",15.dp,secondaryInk)}
  }
  Box(Modifier.size(46.dp).clip(CircleShape).clickable(role=Role.Checkbox,onClick=check).semantics{contentDescription=if(e.status=="已完成")"撤销打卡" else "打卡";stateDescription=e.status},contentAlignment=Alignment.Center){
   Box(Modifier.size(25.dp).clip(CircleShape).background(if(e.status=="已完成")accent else Color.Transparent).border(1.5.dp,if(e.status=="已完成")accent else secondaryInk.copy(alpha=.52f),CircleShape),contentAlignment=Alignment.Center){if(e.status=="已完成")Glyph(Marks.check,null,15.dp,if(dark)Color(0xFF082B29) else Color.White)}
  }
 };Rule()
}
@Composable internal fun WeekGrid(d:LocalDate,tasks:List<Task>,onDay:(LocalDate)->Unit,open:(List<Task>)->Unit){
 val dm=d.monday();val dates=(0..6).map{dm.plusDays(it.toLong())}
 val valid=remember(dm,tasks){tasks.filter{it.date>=dm.toString()&&it.date<=dm.plusDays(6).toString()}.groupBy{it.subject}}
 val order=valid.keys.sortedBy{val n=subjects.indexOf(it);if(n<0)99 else n}
 Column(Modifier.fillMaxWidth()){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)){dates.forEach{date->
   Column(Modifier.weight(1f).heightIn(min=53.dp).clip(RoundedCornerShape(12.dp)).background(if(date==d)accent.copy(alpha=.14f) else Color.Transparent).clickable(role=Role.Button){onDay(date)}.semantics{contentDescription=date.toString()+"，查看当天"},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
    Small(days[date.dayOfWeek.value-1]);Text(date.dayOfMonth.toString(),fontSize=16.sp,fontWeight=FontWeight.SemiBold,color=if(date==d)accent else titleInk)
   }
  }}
  if(order.isEmpty())Box(Modifier.fillMaxWidth().padding(22.dp),contentAlignment=Alignment.Center){Small("本周没有任务")}
  order.forEach{subject->val ts=valid[subject].orEmpty();val per=ts.groupBy{it.date};val hue=tone(subject)
   Row(Modifier.fillMaxWidth().padding(top=11.dp,bottom=5.dp),verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(6.dp).clip(CircleShape).background(hue));Spacer(Modifier.width(7.dp));Text(subject,color=hue,fontSize=13.sp,fontWeight=FontWeight.SemiBold)}
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)){dates.forEach{date->val batch=per[date.toString()].orEmpty()
    val height=(if(LocalDensity.current.fontScale>1.25f)59 else 49).dp
    Box(Modifier.weight(1f).heightIn(min=height).clip(RoundedCornerShape(8.dp)).background(if(batch.isEmpty())secondaryInk.copy(alpha=.045f) else hue.copy(alpha=if(dark).22f else .13f)).then(if(batch.isNotEmpty())Modifier.clickable(role=Role.Button){open(batch)}.semantics{contentDescription="${date}，${subject}，${batch.size} 项，共 ${batch.sumOf{it.minutes}} 分钟"} else Modifier),contentAlignment=Alignment.Center){
     if(batch.isNotEmpty())Column(horizontalAlignment=Alignment.CenterHorizontally){Text("${batch.sumOf{it.minutes}}",fontSize=14.sp,fontWeight=FontWeight.SemiBold,color=titleInk);Text(if(batch.size>1)"分·${batch.size}项" else "分",fontSize=10.sp,lineHeight=15.sp,color=secondaryInk)}
    }
   }}
  }
 }
}
@Composable internal fun ResultLine(n:Node,value:String,choose:(String)->Unit){
 val options=WorkbookCodec.options(n.gate)
 BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=4.dp)){
  val stack=maxWidth<328.dp||LocalDensity.current.fontScale>1.22f
  val head:@Composable ()->Unit={Column(verticalArrangement=Arrangement.spacedBy(2.dp)){
   H(n.name,sz=16);Text(n.date,Modifier.clearAndSetSemantics{contentDescription=n.date+"，"+n.dateKind},color=secondaryInk,fontSize=13.sp,lineHeight=18.sp)
  }}
  if(stack)Column(Modifier.fillMaxWidth().padding(vertical=5.dp)){head();Choices(options,value,choose)}
  else Row(Modifier.fillMaxWidth().heightIn(min=55.dp),verticalAlignment=Alignment.CenterVertically){
   Box(Modifier.weight(1f).padding(end=4.dp)){head()};Choices(options,value,choose)
  }
 };Rule()
}
@Composable internal fun ProgressLine(name:String,tasks:List<Task>,store:PlanStore,open:(()->Unit)?=null){
 val total=tasks.sumOf{it.minutes};val done=tasks.filter{store.rec(it).status=="已完成"};val amount=done.sumOf{it.minutes};val pct=if(total>0)amount.toFloat()/total else 0f
 Column(Modifier.fillMaxWidth().then(if(open!=null)Modifier.clickable(role=Role.Button,onClick=open) else Modifier).padding(vertical=14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){H(name,Modifier.weight(1f),17);Text("${(pct*100).toInt()}%",color=accent,fontSize=17.sp,fontWeight=FontWeight.SemiBold);if(open!=null){Spacer(Modifier.width(6.dp));Glyph(Marks.right,null,12.dp,secondaryInk)}}
  Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(secondaryInk.copy(alpha=.16f)).semantics{progressBarRangeInfo=ProgressBarRangeInfo(pct,0f..1f)}){if(pct>0f)Box(Modifier.fillMaxHeight().fillMaxWidth(pct).background(accent))}
  Small("${done.size}/${tasks.size} 项 · ${timeLabel(amount)} / ${timeLabel(total)}")
 };Rule()
}
