package cn.travelmeter

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import cn.travelmeter.core.*

@Composable
fun SpeedEditor(s: ScreenState, now: Long, dismiss: ()->Unit, save: (Double,Boolean)->Unit) {
    var input by rememberSaveable { mutableStateOf(s.manual?.kmh?.num()?.removeSuffix(".0").orEmpty()) }
    var auto by rememberSaveable { mutableStateOf(s.manual?.autoResume ?: true) }
    val last=rememberSaveable { mutableStateOf(s.lastKmh) }.value
    val limit=s.mode.limit*3.6
    val value=ManualSpeed.parse(input,s.mode)
    val invalid=input.isNotBlank() && value==null
    val focus=LocalFocusManager.current
    fun fill(kmh: Double) { input=kmh.coerceIn(0.0,limit).num().removeSuffix(".0") }
    Dialog(onDismissRequest=dismiss) {
        Surface(shape=RoundedCornerShape(26.dp),color=Panel) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Txt("手动设速",20,TextColor,FontWeight.Bold,Modifier.weight(1f))
                    Txt(if(s.fresh(now)) "当前有定位" else "等待有效定位",12,Dim)
                }
                OutlinedTextField(input,{ input=it },modifier=Modifier.fillMaxWidth(),singleLine=true,
                    shape=RoundedCornerShape(16.dp),isError=invalid,
                    label={ Text("${s.mode.title}地速") },suffix={ Txt("km/h",15,Dim) },
                    placeholder={ Txt("0 – ${limit.num(0)}",22,Dim) },
                    trailingIcon=if(input.isEmpty()) null else ({
                        IconButton({ input="" },Modifier.semantics { contentDescription="清空" }) { Mark(Symbol.Close,Dim,18) }
                    }),
                    textStyle=TextStyle(fontFamily=Numerals,fontSize=32.sp,fontWeight=FontWeight.SemiBold),
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal,imeAction=ImeAction.Done),
                    keyboardActions=KeyboardActions(onDone={ focus.clearFocus() }))
                if (invalid) Txt("请输入 0 到 ${limit.num(0)} 的数值，最多一位小数。",12,Rose)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    for (step in listOf(-5,-1,1,5)) {
                        val base=value ?: last ?: 0.0
                        val enabled=!invalid && if (step>0) base<limit else base>0
                        Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(13.dp)).background(CanvasColor)
                            .clickable(enabled=enabled,role=Role.Button) { fill(base+step) },contentAlignment=Alignment.Center) {
                            Txt(if (step>0) "+$step" else "−${-step}",17,if(enabled) Accent else Dim,FontWeight.SemiBold)
                        }
                    }
                }
                if (last!=null) {
                    TextButton({ fill(last) },contentPadding=PaddingValues(horizontal=2.dp)) {
                        Text("沿用上次地速  ${last.num()} km/h")
                    }
                }
                HorizontalDivider(color=Edge)
                Row(Modifier.fillMaxWidth().clickable { auto=!auto },verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end=6.dp)) {
                        Txt("信号稳定后自动恢复",15,TextColor,FontWeight.SemiBold)
                        Txt(if(auto) "连续 3 次可靠卫星地速后恢复自动" else "点首页「恢复自动」切回实测",12,Dim)
                    }
                    Switch(auto,{ auto=it })
                }
                Txt("隧道中可输入车上显示的速度。手动值仅供参考，记录旅程时单独保存，不改变定位、里程、最高速度或加速度。",13,Dim)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(dismiss,Modifier.weight(1f).heightIn(min=46.dp)) { Text("取消") }
                    Button({ value?.let { save(it,auto) } },Modifier.weight(1.55f).heightIn(min=46.dp),
                        enabled=value!=null) { Text("应用速度") }
                }
            }
        }
    }
}
