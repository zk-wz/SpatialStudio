package com.zkwz.spatialstudio.windowhost

/** The firmware's 43-point R kernel, represented by adjacent weighted linear samples. */
internal object ModelFeatherBlurKernel {
    val weights = listOf(.027369f,.027338f,.027245f,.027091f,.026877f,.026604f,.026274f,.025890f,.025453f,.024967f,.024435f,.023860f,.023246f,.022596f,.021915f,.021206f,.020474f,.019722f,.018955f,.018176f,.017390f,.016600f)
    data class PairTap(val first: Int,val second: Int,val weight: Float,val offset: Float)
    val pairs = (1..19 step 2).map { first ->
        val second=first+1
        val weight=weights[first]+weights[second]
        PairTap(first,second,weight,(first*weights[first]+second*weights[second])/weight)
    }

    fun shader(horizontal: Boolean): String {
        val axis=if(horizontal)"float2(1,0)" else "float2(0,1)"
        val coordinate=if(horizontal)"p.x" else "p.y"
        val limit=if(horizontal)256 else 224
        val taps=pairs.joinToString("\n") {tap ->
            listOf(-1,1).joinToString("\n") {sign ->
                "r+=pairAt(p,${sign*tap.first}.0,${sign*tap.second}.0,${sign*tap.offset},${tap.weight},${weights[tap.first]},${weights[tap.second]});"
            }
        }
        return """uniform shader src;
            float sampleAt(float2 q){if(q.x<0||q.y<0||q.x>=256||q.y>=224)return 0;return src.eval(q).r;}
            float pairAt(float2 p,float a,float b,float offset,float weight,float wa,float wb){
                if($coordinate+min(a,b)>=0&&$coordinate+max(a,b)<$limit)
                    return src.eval(p+$axis*offset).r*weight;
                return sampleAt(p+$axis*a)*wa+sampleAt(p+$axis*b)*wb;
            }
            half4 main(float2 pixel){float2 p=floor(pixel)+.5;
                float r=sampleAt(p)*${weights[0]};$taps
                r+=(sampleAt(p+$axis*21)+sampleAt(p-$axis*21))*${weights[21]};
                return half4(${if(horizontal)"pow(max(r,0),2.5)" else "r"},0,0,1);}
        """.trimIndent()
    }
}
