package cn.travelmeter

import kotlin.math.*

/** Display priorities for the bundled corridors. Several source lists are unordered or branched. */
internal object StationPolicy {
    private val hubs = ("北京 北京南 北京西 北京东 北京北 北京朝阳 北京丰台 北京通州 北京大兴 天津 天津西 天津南 " +
        "上海 上海西 上海虹桥 重庆 重庆北 重庆西 石家庄 石家庄北 石家庄东 太原 太原南 呼和浩特 呼和浩特东 " +
        "沈阳 沈阳北 沈阳南 长春 长春西 哈尔滨 哈尔滨西 济南 济南西 济南东 郑州 郑州东 南京 南京南 " +
        "合肥 合肥西 合肥南 武汉 汉口 武昌 长沙 长沙南 杭州 杭州东 南昌 南昌西 南昌东 福州 福州南 " +
        "广州 广州北 广州东 广州南 广州白云 深圳 深圳北 福田 香港西九龍 香港西九龙 紅磡 红磡 " +
        "西安 西安北 兰州 兰州西 西宁 银川 乌鲁木齐 拉萨 成都 成都东 贵阳 贵阳北 昆明 昆明南 南宁 南宁东 海口 " +
        "青岛 青岛北 大连 大连北 厦门 厦门北 宁波 苏州 苏州北 无锡 无锡东 徐州 徐州东").split(' ').toSet()
    // Use the names of the actual stops in these packs, including separate branch terminals.
    private val ends = mapOf(
        "京九线" to "北京西 深圳 紅磡", "京广高铁" to "北京西 广州南",
        "丰沙铁路" to "北京丰台 沙城", "京包铁路" to "昌平 包头", "京原铁路" to "石景山南 原平",
        "京承铁路" to "双桥 承德", "京通铁路" to "昌平北 通辽", "京广铁路" to "北京丰台 广州",
        "京沪铁路" to "北京 上海", "京哈铁路" to "北京 哈尔滨", "延庆线" to "康庄 延庆",
        "大秦线" to "韩家岭 柳村 铁炉村", "唐包线" to "唐海 曹妃甸北 包头",
        "京沪高铁" to "北京南 上海虹桥", "京哈高铁" to "北京朝阳 哈尔滨",
        "京张高铁 · 京包客专" to "北京北 张家口 包头", "京津城际" to "北京南 天津 滨海",
        "京雄城际" to "北京西 雄安", "京唐城际" to "北京通州 唐山", "津兴城际" to "大兴机场 天津西",
        "怀兴城际 · 廊兴段" to "廊坊北 大兴机场", "西长线" to "北京西 良乡",
        "丰双线" to "丰台西 双桥", "西北环线" to "三家店 沙河", "东北环线" to "北京朝阳 昌平",
        "S2线" to "南口 延庆 沙城", "城市副中心线" to "良乡 乔庄东",
        "怀柔—密云线" to "北京北 清河 怀柔北 古北口", "通密线" to "通州西 密云北 怀柔北",
        "京滨城际" to "北京通州 北辰", "京港高铁" to "北京西 香港西九龍",
        "北京地铁22号线" to "红庙 平谷", "京雄快线" to "大兴机场 雄安",
        "成渝高铁" to "成都东 沙坪坝", "西成高铁" to "西安北 成都东", "成贵高铁" to "成都东 贵阳东",
        "渝贵铁路" to "重庆西 贵阳", "贵广高铁" to "贵阳东 广州南", "宝成铁路" to "宝鸡 成都",
        "兰渝铁路" to "兰州东 渭沱", "徐兰高铁" to "徐州东 兰州西", "银西高铁" to "西安北 吴忠",
        "银兰高铁" to "银川 树屏", "兰新高铁" to "兰州西 乌鲁木齐", "兰新铁路" to "兰州 阿拉山口",
        "兰青铁路" to "河口南 西宁西"
    ).mapValues { it.value.split(' ').toSet() }

    private val terminals = ends.values.flatten().toSet()
    fun key(name: String) = name.trim().removeSuffix("站")
    fun terminal(line: String, name: String, count: Int): Boolean =
        ends[line]?.contains(key(name)) ?: (count == 2)
    fun important(name: String): Boolean = key(name) in hubs || key(name) in terminals
    // Both a close inspection and an intercity overview should be free of minor station dots.
    fun showMinor(metersPerDp: Double) = metersPerDp in 25.0..95.0
}

internal data class LabelBox(val left:Float, val top:Float, val right:Float, val bottom:Float) {
    val x get() = (left + right) / 2
    val y get() = (top + bottom) / 2
    fun overlaps(b: LabelBox) = left < b.right && right > b.left && top < b.bottom && bottom > b.top
    fun pad(p:Float) = LabelBox(left-p,top-p,right+p,bottom+p)
}

/** One collision field per viewport, in physical pixels. Never writes back to the source tracks. */
internal class LabelField(val width:Float, val height:Float, val d:Float) {
    private val occupied = ArrayList<LabelBox>()
    // A sparse sample every 14 dp is enough to prefer a clear stretch over a junction.
    // A mixed cell stays mixed even when the same line is drawn for both directions.
    val step = 14*d
    private val columns = (width/step).toInt()+1
    private val rows = (height/step).toInt()+1
    private val tracks = IntArray(columns*rows)
    private var sequence=0
    fun newLine() = ++sequence
    fun sample(id:Int,x:Float,y:Float) {
        val i=(y/step).toInt().coerceIn(0,rows-1)*columns+(x/step).toInt().coerceIn(0,columns-1)
        tracks[i] = if (tracks[i]==0 || tracks[i]==id) id else -1
    }
    fun crosses(id:Int,b:LabelBox): Boolean {
        for (y in (b.top/step).toInt()..(b.bottom/step).toInt()) {
            for (x in (b.left/step).toInt()..(b.right/step).toInt()) {
                val other=tracks[y*columns+x]
                if (other!=0 && other!=id) return true
            }
        }
        return false
    }
    fun exclude(b:LabelBox) { occupied.add(b) }
    fun free(b:LabelBox) = b.left >= 3*d && b.top >= 3*d && b.right <= width-3*d && b.bottom <= height-3*d &&
        occupied.none { it.overlaps(b) }

    fun pointLabel(x: Float,y: Float,w: Float,priority:Boolean=false): LabelBox? {
        for (i in 0..(if (priority) 7 else 3)) {
            val gap=if (i<4) 9*d else 26*d
            val cx = when(i%4) { 0 -> x+gap+w/2; 1 -> x-gap-w/2; else -> x }
            val cy = when(i%4) { 2 -> y-gap-7*d; 3 -> y+gap+7*d; else -> y }
            val b=LabelBox(cx-w/2-3*d,cy-9*d,cx+w/2+3*d,cy+9*d)
            if (free(b)) {
                exclude(b.pad(3*d))
                return b
            }
        }
        return null
    }
}

/** Clip each actual segment separately, including segments with both ends outside the screen.
 * Sample by distance rather than node count, so long straight sections can host several candidates.
 */
internal class RailSpan(private val field:LabelField) {
    private val id=field.newLine()
    private var points=FloatArray(24)
    private var count=0
    private var next=0f
    var length=0f
        private set
    fun segment(x:Float,y:Float,x1:Float,y1:Float) {
        val w=field.width
        val h=field.height
        if (max(x,x1)<0 || min(x,x1)>w || max(y,y1)<0 || min(y,y1)>h) return
        val dx=x1-x
        val dy=y1-y
        var lo=0f
        var hi=1f
        if (dx!=0f) {
            val a=-x/dx
            val b=(w-x)/dx
            lo=max(lo,min(a,b))
            hi=min(hi,max(a,b))
        }
        if (dy!=0f) {
            val a=-y/dy
            val b=(h-y)/dy
            lo=max(lo,min(a,b))
            hi=min(hi,max(a,b))
        }
        if (hi<=lo) return
        val total=sqrt(dx*dx+dy*dy)
        if (total==0f) return
        val visible=total*(hi-lo)
        length+=visible
        while (next<visible && count < 2048) {
            val f=lo+next/total
            if (count==points.size) points=points.copyOf(count*2)
            points[count++]=x+dx*f
            points[count++]=y+dy*f
            field.sample(id,points[count-2],points[count-1])
            next+=field.step
        }
        next=(next-visible).coerceAtLeast(0f)
    }

    fun place(width:Float): LabelBox? {
        val d=field.d
        if (length < max(60*d,width*1.12f)) return null
        var best: LabelBox?=null
        var score=Float.POSITIVE_INFINITY
        for (i in 0 until count step 2) {
            val x=points[i]
            val y=points[i+1]
            val dx=x-field.width*.47f
            val dy=y-field.height*.48f
            var cost=dx*dx+dy*dy
            if (cost>=score) continue
            val box=LabelBox(x-width/2,y-10*d,x+width/2,y+10*d)
            if (!field.free(box)) continue
            if (field.crosses(id,box)) {
                val penalty=min(field.width,field.height)*.39f
                cost+=penalty*penalty
                if (cost>=score) continue
            }
            best=box
            score=cost
        }
        best?.let { field.exclude(it.pad(7*d)) }
        return best
    }
}
