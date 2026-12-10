package cn.study.offline

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val C @Composable get() = MiuixTheme.colorScheme
internal val dark @Composable get() = isSystemInDarkTheme()
internal val titleInk @Composable get() = if(dark) Color(0xFFF1F4F5) else Color(0xFF152F38)
internal val secondaryInk @Composable get() = if(dark) Color(0xFFB1C2CB) else Color(0xFF435B64)
internal val accent @Composable get() = if(dark) Color(0xFF85DFD1) else Color(0xFF006259)
internal val subjects=listOf("数学","算法","408","英语","AI科研","Anki","周复盘")
internal val states=listOf("未开始","进行中","已完成")
private val lightTones=listOf(0xFF0F776B,0xFF3868A6,0xFF865D15,0xFF954B74,0xFF6C52A4,0xFF257286,0xFF83624E)
private val darkTones=listOf(0xFF8CE3C5,0xFF9CC9FF,0xFFEFC988,0xFFF3ACD0,0xFFCEB5FF,0xFF8EDAEA,0xFFDEB69A)
@Composable internal fun tone(subject:String)=Color((if(dark) darkTones else lightTones)[subjects.indexOf(subject).coerceAtLeast(0)])
internal val days=listOf("一","二","三","四","五","六","日")
internal fun timeLabel(m:Int)=when{m>=60 && m%60==0->"${m/60} 小时";m>=60->"${m/60} 小时 ${m%60} 分";else->"$m 分钟"}
internal object Marks {
 private fun i(name:String, d:String)=ImageVector.Builder(name,24.dp,24.dp,24f,24f).apply{
   addPath(pathData=PathParser().parsePathString(d).toNodes(),stroke=SolidColor(Color.Black),strokeLineWidth=1.85f,strokeLineCap=StrokeCap.Round,strokeLineJoin=StrokeJoin.Round)
 }.build()
 val plan=i("plan","M4 6 Q4 4 6 4 L18 4 Q20 4 20 6 L20 19 Q20 21 18 21 L6 21 Q4 21 4 19 Z M8 2.5 L8 6 M16 2.5 L16 6 M4 9 L20 9 M8 13 L11 13 M8 17 L15 17")
 val progress=i("progress","M4 19.5 L20 19.5 M6 16 L6 12 M11.5 16 L11.5 8 M17 16 L17 4")
 val settings=i("settings","M4 6 L11 6 M15 6 L20 6 M4 12 L7 12 M11 12 L20 12 M4 18 L13 18 M17 18 L20 18 M15 6 A2 2 0 1 1 11 6 A2 2 0 1 1 15 6 M11 12 A2 2 0 1 1 7 12 A2 2 0 1 1 11 12 M17 18 A2 2 0 1 1 13 18 A2 2 0 1 1 17 18")
 val filter=i("filter","M3 6 L21 6 M6 12 L18 12 M9 18 L15 18")
 val file=i("file","M6 3 L14 3 L19 8 L19 20 Q19 21 18 21 L6 21 Q5 21 5 20 L5 4 Q5 3 6 3 Z M14 3 L14 8 L19 8 M8 12 L16 12 M8 16 L14 16")
 val left=i("left","M15 5 L8 12 L15 19")
 val right=i("right","M9 5 L16 12 L9 19")
 val down=i("down","M6 9 L12 15 L18 9")
 val check=i("check","M4 12 L9 17 L20 6")
 val note=i("note","M5 4 L18 4 L20 6 L20 20 L5 20 Z M8 9 L16 9 M8 13 L14 13")
 val history=i("history","M4 12 A8 8 0 1 1 6 17 M4 6 L4 12 L10 12 M12 7 L12 12 L15 14")
}
@Composable internal fun Glyph(v:ImageVector, desc:String?, size:Dp=22.dp, color:Color=titleInk) = Icon(v,desc,Modifier.size(size),color)
@Composable internal fun H(t:String,modifier:Modifier=Modifier,sz:Int=18)=Text(t,modifier,fontWeight=FontWeight.SemiBold,fontSize=sz.sp,lineHeight=(sz+6).sp,color=titleInk)
@Composable internal fun Small(t:String,modifier:Modifier=Modifier)=Text(t,modifier,fontSize=13.sp,lineHeight=18.sp,color=secondaryInk)
@Composable internal fun Plain(t:String,modifier:Modifier=Modifier)=Text(t,modifier,fontSize=15.sp,lineHeight=22.sp,color=titleInk)
@Composable internal fun Rule()=Spacer(Modifier.fillMaxWidth().height(1.dp).background(secondaryInk.copy(alpha=.13f)))
@Composable internal fun IconHit(v:ImageVector,desc:String,fn:()->Unit){Box(Modifier.size(48.dp).clip(CircleShape).clickable(role=Role.Button,onClick=fn),contentAlignment=Alignment.Center){Glyph(v,desc,19.dp)}}
@Composable internal fun GButton(label:String,primary:Boolean=false,action:()->Unit){
 GlassDialogButton(onClick=action,role=if(primary)GlassDialogButtonRole.Primary else GlassDialogButtonRole.Normal,modifier=Modifier.fillMaxWidth()){Text(label,fontSize=15.sp,fontWeight=FontWeight.Medium)}
}
@Composable internal fun Modal(show:Boolean,title:String,b:Backdrop,close:()->Unit,block:@Composable ColumnScope.()->Unit){
 GlassDialog(show=show,backdrop=b,onDismissRequest=close,title=title){Column(Modifier.fillMaxWidth().heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp),content=block)}
}
/** The selected result is a real radio item, not a caption. The entire target is >=48dp high. */
@Composable internal fun Choices(values:List<String>,selected:String,choose:(String)->Unit,modifier:Modifier=Modifier){
 Row(modifier.selectableGroup(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)){
  values.forEach{v->val on=v==selected
   Box(Modifier.selectable(selected=on,role=Role.RadioButton,onClick={choose(v)}).heightIn(min=48.dp).widthIn(min=46.dp),contentAlignment=Alignment.Center){
    Text(v,Modifier.clip(CircleShape).background(if(on)accent.copy(alpha=if(dark).23f else .13f) else Color.Transparent).padding(horizontal=9.dp,vertical=5.dp),color=if(on)accent else secondaryInk,fontSize=13.sp,lineHeight=18.sp,fontWeight=if(on)FontWeight.Bold else FontWeight.Normal)
   }
  }
 }
}
@Composable internal fun LinkRow(label:String,meta:String="",tap:()->Unit){
 Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=tap).heightIn(min=59.dp).padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically){
  H(label,Modifier.weight(1f),16);if(meta.isNotEmpty())Small(meta);Spacer(Modifier.width(6.dp));Glyph(Marks.right,null,14.dp,secondaryInk)
 };Rule()
}
/** The decorative wash and pressure contours are recorded together with real scrolling content.
 * No glass control is inside the recording: refraction samples the actual surface behind it. */
@Composable internal fun Atmosphere(){
 val night=dark
 Canvas(Modifier.fillMaxSize()){
  val w=size.width;val h=size.height;val base=if(night)Color(0xFF0B1822) else Color(0xFFF7FAFA);drawRect(base)
  fun glow(col:Color,x:Float,y:Float,r:Float){drawRect(Brush.radialGradient(listOf(col,col.copy(alpha=0f)),Offset(w*x,h*y),w*r))}
  glow(if(night)Color(0xB428695E) else Color(0xB584D8C6),.94f,.025f,.73f)
  glow(if(night)Color(0x9E373D78) else Color(0x8FC2CCEE),.88f,.23f,.65f)
  glow(if(night)Color(0xA638385E) else Color(0x9DBABCE5),.16f,1.06f,.8f)
  glow(if(night)Color(0xAB206060) else Color(0x9590D8C8),.95f,.91f,.68f)
  val line=if(night)Color(0x1E9CE3D2) else Color(0x2283B4AF)
  repeat(5){i->val dx=w*.044f*i;val p=Path().apply{moveTo(w*.49f+dx,-h*.04f);cubicTo(w*1.08f+dx,h*.11f,w*.72f+dx,h*.19f,w*1.17f+dx,h*.28f)};drawPath(p,line,style=Stroke(width=1.dp.toPx()))}
  repeat(4){i->val dy=h*.017f*i;val p=Path().apply{moveTo(-w*.1f,h*.96f+dy);cubicTo(w*.23f,h*.78f+dy,w*.72f,h*1.16f+dy,w*1.12f,h*.84f+dy)};drawPath(p,line,style=Stroke(width=1.dp.toPx()))}
 }
}
