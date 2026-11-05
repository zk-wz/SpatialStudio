package com.zkwz.spatialstudio.windowhost

import kotlin.math.abs
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Test

/** Compile-only regression specifications; execution requires the user's test authorization. */
class ModelFeatherBlurKernelTest {
    private val original = doubleArrayOf(.027369,.027338,.027245,.027091,.026877,.026604,.026274,.025890,.025453,.024967,.024435,.023860,.023246,.022596,.021915,.021206,.020474,.019722,.018955,.018176,.017390,.016600)

    @Test fun pairedSamplesReconstructEveryOriginalDiscreteCoefficient() {
        val actual=DoubleArray(43)
        actual[21]=ModelFeatherBlurKernel.weights[0].toDouble()
        actual[0]=ModelFeatherBlurKernel.weights[21].toDouble()
        actual[42]=actual[0]
        for(tap in ModelFeatherBlurKernel.pairs)for(sign in listOf(-1,1)) {
            val offset=sign*tap.offset.toDouble()
            val lower=floor(offset).toInt()
            val fraction=offset-lower
            actual[lower+21]+=tap.weight*(1-fraction)
            actual[lower+22]+=tap.weight*fraction
        }
        for(i in actual.indices)assertEquals("coefficient ${i-21}",original[abs(i-21)],actual[i],1e-7)
    }

    @Test fun zeroPaddedEdgesAndInteriorMatchTheOriginalConvolution() {
        for(size in listOf(224,256)) {
            val signals=listOf(
                DoubleArray(size){1.0},
                DoubleArray(size){if(it==0 || it==size-1)1.0 else 0.0},
                DoubleArray(size){if(it==size/2)1.0 else 0.0},
                DoubleArray(size){((it*37)%101)/100.0},
            )
            for(signal in signals)for(position in signal.indices) {
                val expected=(-21..21).sumOf {offset -> at(signal,position+offset)*original[abs(offset)]}
                var actual=at(signal,position)*ModelFeatherBlurKernel.weights[0]
                actual+=(at(signal,position-21)+at(signal,position+21))*ModelFeatherBlurKernel.weights[21]
                for(tap in ModelFeatherBlurKernel.pairs)for(sign in listOf(-1,1)) {
                    val a=position+sign*tap.first
                    val b=position+sign*tap.second
                    actual+=if(a in signal.indices && b in signal.indices) {
                        val q=position+sign*tap.offset.toDouble()
                        val lower=floor(q).toInt();val fraction=q-lower
                        (at(signal,lower)*(1-fraction)+at(signal,lower+1)*fraction)*tap.weight
                    } else at(signal,a)*ModelFeatherBlurKernel.weights[tap.first]+at(signal,b)*ModelFeatherBlurKernel.weights[tap.second]
                }
                assertEquals("length=$size position=$position",expected,actual,2e-6)
            }
        }
    }

    private fun at(signal: DoubleArray,index: Int)=if(index in signal.indices)signal[index] else 0.0
}
