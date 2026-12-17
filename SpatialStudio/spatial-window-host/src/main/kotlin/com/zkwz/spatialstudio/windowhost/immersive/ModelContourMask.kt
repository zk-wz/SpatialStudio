package com.zkwz.spatialstudio.windowhost

import android.graphics.*
import android.hardware.HardwareBuffer
import com.pico.spatial.core.math.Vector3
import java.time.Duration
import java.util.concurrent.Executors
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.*

/** GPU-only immutable mask. Bitmap retains the storage while any recorded UI still references it. */
internal class ModelMaskImage(val buffer: HardwareBuffer,val bitmap: Bitmap) : AutoCloseable {
    val generation=nextGeneration.incrementAndGet()
    private val references=java.util.concurrent.atomic.AtomicInteger(1)
    fun retain(): ModelMaskImage {check(references.incrementAndGet()>1);return this}
    companion object {private val nextGeneration=java.util.concurrent.atomic.AtomicLong()}
    override fun close() {if(references.decrementAndGet()==0)buffer.close()} // Never recycle a bitmap still referenced by a RenderNode.
}
internal data class ModelContourSample(val image: ModelMaskImage,val matrix: List<Float>,val family: Any=image)
internal data class ModelFeatherMask(val samples: List<ModelContourSample>,val raster: ModelMaskImage?=null,val topology: Any=samples.map {it.family}.toSet(),
    val sourceFamilies: Set<Any> = samples.map {it.family}.toSet()) : AutoCloseable {
    // A visual/snapshot may outlive the caster cache entry. Keep its HB open for later JNI sends.
    private val sources=samples.map {it.image}.distinct()
    init {sources.forEach {it.retain()}}
    fun retain(): ModelFeatherMask {sources.forEach {it.retain()};raster?.retain();return this}
    override fun close() {sources.forEach {it.close()};raster?.close()}
    fun nativeSamples(): List<LinuxFeatherSample> = raster?.let {listOf(LinuxFeatherSample(it.buffer,it.generation,
        listOf(1f,0f,0f,0f,1f,0f,0f,0f,1f)))}?:samples.map {LinuxFeatherSample(it.image.buffer,it.image.generation,it.matrix)}
}
internal data class ModelContourPolygon(val points: List<Float>,val inverseDepth: List<Float>)

/** Shared perspective aperture for a caster, independent of any receiver's plane or dimensions. */
internal class ModelContourFrame(val eye: Vector3,center: Vector3) {
    val normal=unit(center-eye)
    val x=unit(cross(normal,if(abs(normal.y)>.95f)Vector3(0f,0f,1f)else Vector3(0f,1f,0f)))
    val y=cross(x,normal)
    fun matrix(origin: Vector3,u: Vector3,v: Vector3): List<Float> {
        val o=origin-eye
        val z=listOf(dot(u,normal),dot(v,normal),dot(o,normal))
        val a=listOf(dot(u,x),dot(v,x),dot(o,x))
        val b=listOf(dot(u,y),dot(v,y),dot(o,y))
        return (0..2).map {.5f*(z[it]+a[it])}+(0..2).map {.5f*z[it]-.5f/ASPECT*b[it]}+z
    }
    fun project(point: Vector3): Pair<Float,Float>? {
        val p=point-eye;val z=dot(p,normal)
        if(z<=.0001f)return null
        return (.5f+dot(p,x)/z*.5f)*WIDTH to (.5f-dot(p,y)/z*.5f/ASPECT)*HEIGHT
    }
    companion object {
        const val WIDTH=256
        const val HEIGHT=224
        const val ASPECT=HEIGHT.toFloat()/WIDTH
        fun dot(a: Vector3,b: Vector3)=a.x*b.x+a.y*b.y+a.z*b.z
        fun cross(a: Vector3,b: Vector3)=Vector3(a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x)
        fun unit(v: Vector3)=v/sqrt(dot(v,v)).coerceAtLeast(.00001f)
    }
}

/** Only the first seven rings expand R. The firmware's 42/56 rings extend depth alone,
 * and the very next pass consumes only R, both during preparation and real draws. */
internal inline fun forEachContourExpansionTap(sample: (Int,Int)->Unit) {
    val directions=Array(12) {val a=it*PI/6;cos(a) to sin(a)}
    for(radius in 4..28 step 4)for((x,y) in directions)
        sample(round(x*radius).toInt(),round(y*radius).toInt())
}

/** One GPU expansion/blur per caster; receivers sample the same result. No CPU pixels or readback. */
internal class ModelContourRenderer : AutoCloseable {
    val executor=Executors.newSingleThreadExecutor {r ->Thread(r,"model-contour-mask")}
    val dispatcher=executor.asCoroutineDispatcher()
    private data class Cached(val silhouette: List<List<Int>>,val image: ModelMaskImage)
    private val cache=mutableMapOf<Any,Cached>()
    private data class Receiver(val samples: List<ModelContourSample>,val image: ModelMaskImage)
    private val receivers=mutableMapOf<Any,Receiver>()
    // Reuse only the program owner. shader() still rebinds every input and uniform for each draw.
    private val receiverShaders=mutableMapOf<Any,ModelMaskShader>()
    private val snapshotShader=ModelMaskShader()
    private val linear=ColorSpace.get(ColorSpace.Named.LINEAR_EXTENDED_SRGB)
    @Volatile private var closed=false
    private val inFlight=java.util.concurrent.atomic.AtomicInteger()
    private val expand by lazy {RuntimeShader(expandShader())}
    private val vertical by lazy {RuntimeShader(ModelFeatherBlurKernel.shader(false))}
    private val horizontal by lazy {RuntimeShader(ModelFeatherBlurKernel.shader(true))}
    private val depth by lazy {RuntimeShader("uniform float3 invZ; half4 main(float2 p) {float d=dot(invZ,float3(p,1));return half4(1,max(d,0.0001),0,1);}")}
    private var preparationPhase=0
    private var preparationInput: ModelMaskImage?=null
    private var preparation: ModelFeatherMask?=null
    private data class Scratch(val image: ModelMaskImage,val renderer: HardwareBufferRenderer)
    private val scratch=mutableListOf<Scratch>()
    private fun scratch(index: Int): Scratch {
        while(scratch.size<=index) {
            val buffer=allocate();val bitmap=checkNotNull(Bitmap.wrapHardwareBuffer(buffer,linear))
            scratch+=Scratch(ModelMaskImage(buffer,bitmap),HardwareBufferRenderer(buffer))
        }
        return scratch[index]
    }
    private fun allocate()=HardwareBuffer.create(256,224,HardwareBuffer.RGBA_FP16,1,
        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
    private var rebuilt=0L
    /** At most one real GPU pass per idle request, sharing the evaluation's exclusive work slot. */
    suspend fun prepareStep(): ModelFeatherMask? {
        check(!closed)
        preparation?.let {return it}
        // A real caster has already exercised all four passes: reuse its immutable output.
        cache.values.firstOrNull()?.image?.let {return prepareSample(it)}
        when(preparationPhase) {
            0 -> {
                val node=RenderNode("contour-preparation").apply {setPosition(0,0,256,224)}
                val canvas=node.beginRecording(256,224)
                canvas.drawColor(Color.BLACK)
                depth.setFloatUniform("invZ",0f,0f,1f)
                canvas.drawRect(80f,64f,176f,160f,Paint().apply {shader=depth})
                node.endRecording()
                preparationInput=draw(node,scratch(0),"ss.mask.prepare_source")
            }
            1 -> preparationInput=filter(expand,checkNotNull(preparationInput),scratch(1),label="ss.mask.prepare_expand")
            2 -> preparationInput=filter(vertical,checkNotNull(preparationInput),scratch(2),BitmapShader.FILTER_MODE_LINEAR,"ss.mask.prepare_v")
            3 -> {
                val image=filter(horizontal,checkNotNull(preparationInput),null,BitmapShader.FILTER_MODE_LINEAR,"ss.mask.prepare_h")
                try {return prepareSample(image)}finally {image.close();preparationInput=null}
            }
        }
        preparationPhase++
        return null
    }
    private fun prepareSample(image: ModelMaskImage): ModelFeatherMask {
        // z=0 rejects every sample before texture lookup: no pixels can be erased during preparation.
        return ModelFeatherMask(listOf(ModelContourSample(image,List(9){0f}))).also {preparation=it}
    }
    suspend fun caster(key: Any,polygons: List<ModelContourPolygon>): ModelMaskImage {
        check(!closed)
        // R after expansion/blur depends on occupied silhouettes, not positive depth magnitude.
        // A 1/16-texel cache key rejects floating-point pose noise, without rerunning all GPU passes.
        fun silhouette(value: List<ModelContourPolygon>)=value.map {it.points.map {p ->round(p*16).toInt()}}
        val silhouette=silhouette(polygons)
        cache[key]?.takeIf {it.silhouette==silhouette}?.let {return it.image}
        // An actual evaluation may overwrite scratch between idle steps; never continue a stale chain.
        preparationPhase=0;preparationInput=null
        ModelRenderTrace.counter("ss.mask.caster_rebuilds",++rebuilt)
        val node=RenderNode("caster-contour").apply {setPosition(0,0,256,224);setClipToBounds(true)}
        val canvas=node.beginRecording(256,224)
        canvas.drawColor(Color.BLACK)
        // Each plane writes occupancy R and inverse camera depth G. Frontmost depth wins by sort.
        for(polygon in polygons.sortedBy {it.inverseDepth[2]}) {
            depth.setFloatUniform("invZ",polygon.inverseDepth.toFloatArray())
            val path=Path();polygon.points.chunked(2).forEachIndexed {i,p ->if(i==0)path.moveTo(p[0],p[1])else path.lineTo(p[0],p[1])};path.close()
            canvas.drawPath(path,Paint(Paint.ANTI_ALIAS_FLAG).apply {shader=depth})
        }
        node.endRecording()
        // Explicitly materialise every pass at 256x224. A nested shader must not multiply tap counts.
        val source=draw(node,scratch(0),"ss.mask.source")
        val expanded=filter(expand,source,scratch(1),label="ss.mask.expand")
        val blurred=filter(vertical,expanded,scratch(2),BitmapShader.FILTER_MODE_LINEAR,"ss.mask.blur_v")
        val image=filter(horizontal,blurred,null,BitmapShader.FILTER_MODE_LINEAR,"ss.mask.blur_h")
        cache.put(key,Cached(silhouette,image))?.image?.close()
        return image
    }
    suspend fun receiver(key: Any,mask: ModelFeatherMask): ModelMaskImage {
        receivers[key]?.takeIf {it.samples==mask.samples}?.let {return it.image.retain()}
        val node=RenderNode("receiver-mask").apply {setPosition(0,0,256,224)}
        val canvas=node.beginRecording(256,224)
        canvas.drawColor(Color.TRANSPARENT,BlendMode.CLEAR)
        canvas.drawRect(0f,0f,256f,224f,Paint().apply {
            shader=receiverShaders.getOrPut(key){ModelMaskShader()}.shader(mask,256f,224f,false)
        })
        node.endRecording()
        val image=draw(node)
        receivers.put(key,Receiver(mask.samples,image))?.image?.close()
        return image.retain()
    }
    /** Flatten an interrupted crossfade once; regular animation changes only a shader uniform. */
    suspend fun snapshot(current: ModelFeatherMask?,previous: ModelFeatherMask?,blend: Float): ModelFeatherMask {
        val node=RenderNode("feather-transition-snapshot").apply {setPosition(0,0,256,224)}
        val canvas=node.beginRecording(256,224)
        canvas.drawRect(0f,0f,256f,224f,Paint().apply {
            shader=snapshotShader.shader(current,256f,224f,false,previous,blend)
        })
        node.endRecording()
        val image=draw(node,label="ss.mask.snapshot")
        return ModelFeatherMask(listOf(ModelContourSample(image,listOf(1f,0f,0f,0f,1f,0f,0f,0f,1f))),image,Any(),
            current?.sourceFamilies.orEmpty()+previous?.sourceFamilies.orEmpty())
    }
    private suspend fun filter(shader: RuntimeShader,input: ModelMaskImage,target: Scratch?,filterMode: Int=BitmapShader.FILTER_MODE_NEAREST,label: String="ss.mask.filter"): ModelMaskImage {
        shader.setInputBuffer("src",BitmapShader(input.bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply {setFilterMode(filterMode)})
        val node=RenderNode("contour-pass").apply {setPosition(0,0,256,224)}
        val canvas=node.beginRecording(256,224)
        canvas.drawRect(0f,0f,256f,224f,Paint().apply {this.shader=shader})
        node.endRecording()
        return draw(node,target,label)
    }
    private suspend fun draw(node: RenderNode,target: Scratch?=null,label: String="ss.mask.receiver"): ModelMaskImage = suspendCancellableCoroutine {continuation ->
        val traceCookie=ModelRenderTrace.beginAsync(label)
        var owned: ModelMaskImage?=null
        var transientRenderer: HardwareBufferRenderer?=null
        var submitted=false
        try {
            // A fresh SkImage identity is required after writing a scratch buffer again; otherwise
            // an image-filter cache may reuse the previous immutable bitmap's result.
            val image=target?.let {ModelMaskImage(it.image.buffer,checkNotNull(Bitmap.wrapHardwareBuffer(it.image.buffer,linear)))}?:run {
                val buffer=allocate()
                try {ModelMaskImage(buffer,checkNotNull(Bitmap.wrapHardwareBuffer(buffer,linear)))}
                catch(error: Throwable){buffer.close();throw error}
            }.also {owned=it}
            val renderer=target?.renderer?:HardwareBufferRenderer(image.buffer).also {transientRenderer=it}
            renderer.setContentRoot(node)
            inFlight.incrementAndGet();submitted=true
            renderer.obtainRenderRequest().setColorSpace(linear).draw(executor) {result ->
                try {
                    check(result.status==HardwareBufferRenderer.RenderResult.SUCCESS) {"mask GPU submission failed"}
                    result.fence.use {check(ModelRenderTrace.section("ss.mask.fence_wait") {it.await(Duration.ofMillis(500))}) {"mask GPU fence timed out"}}
                    if(continuation.isActive)continuation.resume(image)else if(target==null)image.close()
                } catch(error: Throwable) {
                    if(target==null)image.close();if(continuation.isActive)continuation.resumeWithException(error)
                } finally {
                    ModelRenderTrace.endAsync(label,traceCookie)
                    transientRenderer?.close();node.discardDisplayList()
                    if(inFlight.decrementAndGet()==0 && closed)finishClose()
                }
            }
        } catch(error: Throwable) {
            ModelRenderTrace.endAsync(label,traceCookie)
            if(target==null)owned?.close();transientRenderer?.close();node.discardDisplayList()
            if(submitted && inFlight.decrementAndGet()==0 && closed)finishClose()
            if(continuation.isActive)continuation.resumeWithException(error)
        }
    }
    fun prune(keys: Set<Any>,receiverKeys: Set<Any>) {
        cache.keys.filter {it !in keys}.forEach {cache.remove(it)?.image?.close()}
        receivers.keys.filter {it !in receiverKeys}.forEach {receivers.remove(it)?.image?.close()}
        receiverShaders.keys.filter {it !in receiverKeys}.forEach {receiverShaders.remove(it)?.clear()}
    }
    override fun close() {
        closed=true
        executor.execute {cache.values.forEach {it.image.close()};cache.clear();receivers.values.forEach{it.image.close()};receivers.clear();if(inFlight.get()==0)finishClose()}
    }
    private fun finishClose() {
        preparation?.close();preparation=null;preparationInput=null
        scratch.forEach {it.renderer.close();it.image.close()};scratch.clear()
        receiverShaders.values.forEach {it.clear()};receiverShaders.clear();snapshotShader.clear()
        dispatcher.close()
    }
    companion object {
        private fun expandShader(): String {
            val search=buildString {
                forEachContourExpansionTap {dx,dy ->
                    appendLine("if(d<0.0001){float g=sampleAt(p+float2($dx,$dy)).g;if(g>0.0001){d=g;r=1;}}")
                }
            }
            return """uniform shader src;
                half4 sampleAt(float2 p){if(p.x<0||p.y<0||p.x>=256||p.y>=224)return half4(0);return src.eval(floor(p)+.5);}
                half4 main(float2 p){float d=sampleAt(p).g;float r=d>0.0001?1:0;
                $search
                return half4(r,d,0,1);}
            """.trimIndent()
        }
    }
}

/** Each receiver samples shared caster textures with its full projective mapping, not a fitted circle. */
internal class ModelMaskShader {
    private val programs=linkedMapOf<Pair<Int,Int>,RuntimeShader>()
    private var preparationIndex=0
    private companion object {val common=listOf(1 to 0,0 to 1,1 to 1)}
    fun clear() {programs.clear();preparationIndex=0}
    /** CPU-side program construction only; the owner separately submits a neutral real draw. */
    fun prepareStep(): Boolean {
        while(preparationIndex<common.size) {
            val key=common[preparationIndex++]
            if(key !in programs){program(key.first,key.second);return true}
        }
        return false
    }
    private fun program(current: Int,old: Int): RuntimeShader {
        val key=current to old
        val program=programs.getOrPut(key) {
            val count=current+old
            val declarations=(0 until count).joinToString("\n") {"uniform shader tex$it;uniform float3 a$it;uniform float3 b$it;uniform float3 c$it;"}
            fun samples(range: IntRange,t: String)=range.joinToString("\n") {"{float z=dot(c$it,p);if(z>0.00001){float2 uv=float2(dot(a$it,p),dot(b$it,p))/z;if(all(greaterThanEqual(uv,float2(0)))&&all(lessThanEqual(uv,float2(1))))$t*=1-tex$it.eval(uv*float2(256,224)).r;}}"}
            RuntimeShader("$declarations uniform float2 size;uniform float erase;uniform float blend;uniform float edgeLeft;uniform float edgeRight;uniform float edgeTop;uniform float edgeBottom;uniform float edgeFade;half4 main(float2 pixel){float3 p=float3(pixel/size,1);float t=1;float old=1;${samples(0 until current,"t")}${samples(current until count,"old")}float m=clamp(mix(1-old,1-t,blend),0,1);float wx=max(edgeFade*size.x,1.0);float wy=max(edgeFade*size.y,1.0);float g=1.0;if(edgeLeft>.5)g*=smoothstep(0.0,wx,pixel.x);if(edgeRight>.5)g*=smoothstep(0.0,wx,size.x-pixel.x);if(edgeTop>.5)g*=smoothstep(0.0,wy,pixel.y);if(edgeBottom>.5)g*=smoothstep(0.0,wy,size.y-pixel.y);m=max(m,1.0-g);return erase>.5?half4(0,0,0,m):half4(m,m,m,1);}")
        }
        if(programs.size>8)programs.remove(programs.keys.first())
        return program
    }
    fun shader(mask: ModelFeatherMask?,width: Float,height: Float,erase: Boolean=true,
        previous: ModelFeatherMask?=null,blend: Float=1f,edge: ModelEdgeFade?=null): RuntimeShader {
        val current=mask?.samples.orEmpty();val old=previous?.samples.orEmpty()
        val program=program(current.size,old.size)
        return program.apply {
            setFloatUniform("size",width,height);setFloatUniform("erase",if(erase)1f else 0f);setFloatUniform("blend",blend)
            setFloatUniform("edgeLeft",if(edge?.horizontal==ModelHorizontalEdge.LEFT)1f else 0f)
            setFloatUniform("edgeRight",if(edge?.horizontal==ModelHorizontalEdge.RIGHT)1f else 0f)
            setFloatUniform("edgeTop",if(edge?.vertical==ModelVerticalEdge.TOP)1f else 0f)
            setFloatUniform("edgeBottom",if(edge?.vertical==ModelVerticalEdge.BOTTOM)1f else 0f)
            setFloatUniform("edgeFade",edge?.fraction?:0f)
            for(i in 0 until current.size+old.size) {
                val s=if(i<current.size)current[i] else old[i-current.size]
                setInputBuffer("tex$i",BitmapShader(s.image.bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply {setFilterMode(BitmapShader.FILTER_MODE_LINEAR)})
                val m=s.matrix
                setFloatUniform("a$i",m[0],m[1],m[2])
                setFloatUniform("b$i",m[3],m[4],m[5])
                setFloatUniform("c$i",m[6],m[7],m[8])
            }
        }
    }
}
