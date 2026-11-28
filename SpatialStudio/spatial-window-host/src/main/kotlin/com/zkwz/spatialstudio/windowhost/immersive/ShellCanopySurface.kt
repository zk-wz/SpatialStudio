package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector2
import kotlin.math.*

/** Conformal reference lattice: orthogonal equal-speed tangents, never a body-size owner. */
internal class ShellCanopySurface(preferences: DesktopPreferences) {
    val radius = preferences.layoutDistanceM.toDouble()
    val step = ShellDesktopDefaults.SNAP_STEP_M
    val halfColumns = ShellCanopyBounds.RIGHT
    val bottomRow = ShellCanopyBounds.BOTTOM
    val topRow = ShellCanopyBounds.TOP
    private val totalTurn = preferences.canopyVerticalBendDegrees * PI / 180
    private val subdivisions = 16
    private val increment = step/subdivisions
    private val zero = -bottomRow*subdivisions
    private data class Meridian(val radius: Double,val height: Double) {
        operator fun plus(other: Meridian)=Meridian(radius+other.radius,height+other.height)
        operator fun times(factor: Double)=Meridian(radius*factor,height*factor)
    }
    private val meridian = Array((topRow-bottomRow)*subdivisions+1) {Meridian(radius,0.0)}
    private class SnapBand(val sections: List<ShellSnapSection>) {
        val bottom = sections.minOf { it.y }
        val top = sections.maxOf { it.y }
        val minRadiusSquared = sections.minOf { it.radial * it.radial }
        val maxRadiusSquared = sections.maxOf { it.radial * it.radial }
    }
    private val snapBands by lazy {
        val sections = meridian.mapIndexed { i, point ->
            ShellSnapSection(point.height, point.radius, (i - zero) * increment)
        }
        (0 until sections.lastIndex step subdivisions).map { i ->
            SnapBand(sections.subList(i, minOf(i + subdivisions + 1, sections.size)))
        }
    }

    /** Nonzero gentle centre bend and a smooth sixth-power shoulder; endpoint turns sum to A. */
    internal fun meridianTurn(v: Double): Double {
        val end=(if(v>=0)topRow else bottomRow)*step
        val t=v/end
        return totalTurn*end/((topRow-bottomRow)*step)*(.1*t+.9*t.pow(6))
    }
    private fun derivative(v: Double,p: Meridian): Meridian {
        val beta=meridianTurn(v);val scale=p.radius/radius
        return Meridian(-scale*sin(beta),scale*cos(beta))
    }
    init {
        fun integrate(index: Int,direction: Int) {
            val v=(index-zero)*increment;val h=increment*direction
            val p=meridian[index]
            val a=derivative(v,p)
            val b=derivative(v+h/2,p+a*(h/2))
            val c=derivative(v+h/2,p+b*(h/2))
            val d=derivative(v+h,p+c*h)
            meridian[index+direction]=p+(a+b*2.0+c*2.0+d)*(h/6)
        }
        for(i in zero until meridian.lastIndex)integrate(i,1)
        for(i in zero downTo 1)integrate(i,-1)
    }
    /** Cubic Hermite interpolation keeps the shared meridian and its first derivative continuous. */
    private fun section(v: Double): Meridian {
        val coordinate=(v/increment+zero).coerceIn(0.0,meridian.lastIndex.toDouble())
        val i=floor(coordinate).toInt().coerceAtMost(meridian.lastIndex-1)
        val t=coordinate-i;val t2=t*t;val t3=t2*t
        val a=meridian[i];val b=meridian[i+1]
        return a*(2*t3-3*t2+1)+derivative((i-zero)*increment,a)*(increment*(t3-2*t2+t))+
            b*(-2*t3+3*t2)+derivative((i+1-zero)*increment,b)*(increment*(t3-t2))
    }
    fun point(u: Double,v: Double): Vector3 {
        val a=u/radius;val p=section(v)
        return Vector3((p.radius*sin(a)).toFloat(),p.height.toFloat(),(radius-p.radius*cos(a)).toFloat())
    }

    /** First visible intersection, including folded meridian sections. */
    internal fun snapProjection(ray: ShellSnapRay): ShellSnapProjection? {
        var nearest: ShellSnapProjection? = null
        val halfAngle = halfColumns * step / radius
        for (band in snapBands) {
            if (!ray.overlapsBand(band.bottom, band.top, band.minRadiusSquared, band.maxRadiusSquared,
                    nearest?.t ?: ray.limit)) continue
            for (i in 1 until band.sections.size) {
                val hit = ray.intersect(band.sections[i - 1], band.sections[i], halfAngle, nearest?.t ?: ray.limit)
                if (hit != null) nearest = hit
            }
        }
        return nearest
    }
    /** Rotation gives u exactly; a nearest meridian segment seeds a continuous 1D projection. */
    fun coordinates(point: Vector3,near: Pair<Double,Double> = 0.0 to 0.0): Pair<Double,Double> {
        val angle=atan2(point.x.toDouble(),radius-point.z)
        val u=radius*(angle+2*PI*round((near.first/radius-angle)/(2*PI)))
        val radial=hypot(point.x.toDouble(),radius-point.z);val height=point.y.toDouble()
        var best=Double.POSITIVE_INFINITY;var v=near.second
        for(i in 0 until meridian.lastIndex) {
            val a=meridian[i];val b=meridian[i+1]
            val dr=b.radius-a.radius;val dy=b.height-a.height
            val t=(((radial-a.radius)*dr+(height-a.height)*dy)/(dr*dr+dy*dy)).coerceIn(0.0,1.0)
            val error=(a.radius+t*dr-radial).pow(2)+(a.height+t*dy-height).pow(2)
            if(error<best) {best=error;v=(i+t-zero)*increment}
        }
        repeat(6) {
            val p=section(v);val d=derivative(v,p)
            val correction=((radial-p.radius)*d.radius+(height-p.height)*d.height)/
                (d.radius*d.radius+d.height*d.height)
            v=(v+correction.coerceIn(-increment,increment)).coerceIn(bottomRow*step,topRow*step)
        }
        return u to v
    }

    /** Match the edge directions and visually balance the region in the fixed reference view. */
    fun regionPose(x: Double,y: Double,width: Double,height: Double): ShellPose {
        val left=x*step;val right=(x+width)*step
        val bottom=y*step;val top=(y+height)*step
        val bottomLeft=point(left,bottom);val bottomRight=point(right,bottom)
        val topLeft=point(left,top);val topRight=point(right,top)
        val horizontal=(bottomRight-bottomLeft)+(topRight-topLeft)
        val vertical=(topLeft-bottomLeft)+(topRight-bottomRight)
        // On this surface of revolution the averaged horizontal edge is horizontal and
        // orthogonal to the averaged vertical edge. Resolve the latter in the yawed frame.
        val yaw=atan2(-horizontal.z.toDouble(),horizontal.x.toDouble())
        val localUpZ=sin(yaw)*vertical.x+cos(yaw)*vertical.z
        val pitch=atan2(localUpZ,vertical.y.toDouble())
        val rotation=Quat(Vector3(0f,1f,0f),yaw.toFloat())
            .times(Quat(Vector3(1f,0f,0f),pitch.toFloat())).normalize()
        val centre=point((left+right)/2,(bottom+top)/2)
        val up=rotation.rotateVector(Vector3(0f,1f,0f))
        val normal=rotation.rotateVector(Vector3(0f,0f,1f))
        val eye=Vector3(0f,0f,radius.toFloat())
        val planeDistance=dot(centre-eye,normal)
        val eyeUp=dot(eye-centre,up)
        var weightedOffset=0.0;var weights=0.0
        for(i in 0..4) {
            val upper=when(i) {0->topLeft;4->topRight;else->point(left+(right-left)*i/4,top)}-eye
            val lower=when(i) {0->bottomLeft;4->bottomRight;else->point(left+(right-left)*i/4,bottom)}-eye
            val upperNormal=dot(upper,normal);val lowerNormal=dot(lower,normal)
            val product=upperNormal*lowerNormal
            val inverseLengths=1/(dot(upper,upper)*dot(lower,lower))
            val weight=product*product*inverseLengths
            // Pairwise cosine-squared weights cancel the individual ray/plane denominators.
            // This is the weighted midpoint of both projected edges, without grazing-ray division.
            weightedOffset+=weight*eyeUp+planeDistance*product*inverseLengths*
                (lowerNormal*dot(upper,up)+upperNormal*dot(lower,up))/2
            weights+=weight
        }
        return ShellPose(centre+up*(weightedOffset/weights).toFloat(),rotation)
    }

    private fun dot(a: Vector3,b: Vector3)=a.x.toDouble()*b.x+a.y.toDouble()*b.y+a.z.toDouble()*b.z

    /** Fine line strips tessellate a single continuous surface; they do not own input. */
    fun mesh(): ShellPlanarMesh =
        regionMesh(ShellCanopyBounds.LEFT.toDouble(), ShellCanopyBounds.RIGHT.toDouble(),
            bottomRow.toDouble(), topRow.toDouble(), ShellPreviewAppearance.gridLineWidth)

    /** Glass face uses the exact existing curved coordinates and continuous cell tessellation. */
    fun previewFace(member: ShellCanopyMember): ShellPlanarMesh {
        val columns = ceil(member.width).toInt()
        val rows = ceil(member.height).toInt()
        val positions = ArrayList<Vector3>((columns + 1) * (rows + 1))
        val uv = ArrayList<Vector2>((columns + 1) * (rows + 1))
        for (row in 0..rows) for (column in 0..columns) {
            val x = column.toDouble() / columns
            val y = row.toDouble() / rows
            val u = (member.x + member.width * x) * step
            val v = (member.y + member.height * y) * step
            positions += point(u.coerceIn(ShellCanopyBounds.LEFT * step, ShellCanopyBounds.RIGHT * step),
                v.coerceIn(bottomRow * step, topRow * step))
            // Texture v grows from the lower edge, as in the existing curved photo plane.
            uv += Vector2(x.toFloat(), y.toFloat())
        }
        val indices = ArrayList<Int>(columns * rows * 6)
        val stride = columns + 1
        for (row in 0 until rows) for (column in 0 until columns) {
            val a = row * stride + column
            val b = a + 1
            val c = a + stride
            val d = c + 1
            indices += a; indices += b; indices += d
            indices += a; indices += d; indices += c
        }
        return ShellPlanarMesh(positions, indices, uv)
    }

    private fun regionMesh(x0: Double,x1: Double,y0: Double,y1: Double,lineWidth: Double): ShellPlanarMesh {
        val vertices=ArrayList<Vector3>();val indices=ArrayList<Int>()
        val halfLine=lineWidth/2
        fun clippedPoint(u: Double,v: Double)=point(u.coerceIn(ShellCanopyBounds.LEFT*step,ShellCanopyBounds.RIGHT*step),
            v.coerceIn(bottomRow*step,topRow*step))
        fun strip(u0: Double,v0: Double,u1: Double,v1: Double,horizontal: Boolean) {
            val n=vertices.size
            if(horizontal) {
                vertices+=clippedPoint(u0,v0-halfLine);vertices+=clippedPoint(u1,v1-halfLine)
                vertices+=clippedPoint(u1,v1+halfLine);vertices+=clippedPoint(u0,v0+halfLine)
            } else {
                vertices+=clippedPoint(u0-halfLine,v0);vertices+=clippedPoint(u1-halfLine,v1)
                vertices+=clippedPoint(u1+halfLine,v1);vertices+=clippedPoint(u0+halfLine,v0)
            }
            indices+=n;indices+=n+1;indices+=n+2;indices+=n;indices+=n+2;indices+=n+3
        }
        val columns=(ceil(x0).toInt()..floor(x1).toInt()).map {it.toDouble()}
        val rows=(ceil(y0).toInt()..floor(y1).toInt()).map {it.toDouble()}
        val verticalSegments=ceil(y1-y0).toInt()
        val horizontalSegments=ceil(x1-x0).toInt()
        for(x in columns)for(i in 0 until verticalSegments) {
            val a=y0+(y1-y0)*i/verticalSegments;val b=y0+(y1-y0)*(i+1)/verticalSegments
            strip(x*step,a*step,x*step,b*step,false)
        }
        for(y in rows)for(i in 0 until horizontalSegments) {
            val a=x0+(x1-x0)*i/horizontalSegments;val b=x0+(x1-x0)*(i+1)/horizontalSegments
            strip(a*step,y*step,b*step,y*step,true)
        }
        return ShellPlanarMesh(vertices,indices)
    }
}
