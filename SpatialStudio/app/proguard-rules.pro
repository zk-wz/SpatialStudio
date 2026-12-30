# 默认 optimize 规则只保证存活的 native 名字稳定；本项目的导出表还包含从外部核对的入口。
-keep,includedescriptorclasses class com.zkwz.spatialstudio.NativeBridge { native <methods>; }
-keep,includedescriptorclasses class com.zkwz.spatialstudio.compositor.CompositorNative { native <methods>; }
-keep,includedescriptorclasses class com.zkwz.spatialstudio.codec.CodecPixels { native <methods>; }

# compositor_jni.rs 的 FindClass / GetMethodID 与解压工作线程的进度回调。
-keep,includedescriptorclasses interface com.zkwz.spatialstudio.compositor.CompositorNative$CompositorListener {
    public void on*(...);
    public boolean onWindow*(...);
    public int onWindowRequest(...);
}
-keepclassmembers,includedescriptorclasses class * implements com.zkwz.spatialstudio.compositor.CompositorNative$CompositorListener {
    public void on*(...);
    public boolean onWindow*(...);
    public int onWindowRequest(...);
}
-keep interface com.zkwz.spatialstudio.NativeBridge$RootfsProgressListener {
    public void onProgress(long,long,java.lang.String);
}
-keepclassmembers class * implements com.zkwz.spatialstudio.NativeBridge$RootfsProgressListener {
    public void onProgress(long,long,java.lang.String);
}

# BOM 6.3.4 的 platform/core AAR。ROM 里的 SpaceWindowManager 等不属于本包。
-keep class com.pico.spatial.ui.platform.SpatialAudioEffectPlayerImpl {
    public <init>(android.view.View);
    public void cancel$platform_release();
}
-keep,includedescriptorclasses class com.pico.spatial.core.container.ContextExtKt {
    public static com.pico.spatial.core.container.SpatialContainer retrieveSpatialContainer(android.app.Activity);
    public static com.pico.spatial.core.container.SpatialContainerStateObservable getSpatialContainerStateObservable(android.app.Activity);
}
-keepclassmembers class com.pico.spatial.core.container.SpatialContainer {
    public int getContainerId$spatialsdk_core_core();
}

# ONNX Runtime 1.22.0 的 libonnxruntime4j_jni.so 通过类名和构造签名创建结果与元数据。
-keep interface ai.onnxruntime.OnnxValue
-keep class ai.onnxruntime.OrtException { <init>(int,java.lang.String); }
-keep,includedescriptorclasses class ai.onnxruntime.NodeInfo { <init>(java.lang.String,ai.onnxruntime.ValueInfo); }
-keep class ai.onnxruntime.TensorInfo { <init>(long[],java.lang.String[],int); }
-keep class ai.onnxruntime.MapInfo { <init>(int,int,int); }
-keep class ai.onnxruntime.SequenceInfo {
    <init>(int,int);
    <init>(int,ai.onnxruntime.MapInfo);
}
-keep class ai.onnxruntime.OnnxTensor { <init>(long,long,ai.onnxruntime.TensorInfo); }
-keep class ai.onnxruntime.OnnxSparseTensor { <init>(long,long,int,ai.onnxruntime.TensorInfo); }
-keep class ai.onnxruntime.OnnxMap { <init>(long,long,ai.onnxruntime.MapInfo); }
-keep class ai.onnxruntime.OnnxSequence { <init>(long,long,ai.onnxruntime.SequenceInfo); }
-keep class ai.onnxruntime.OnnxModelMetadata {
    <init>(java.lang.String,java.lang.String,java.lang.String,java.lang.String,java.lang.String,long,java.lang.String[]);
}

# OpenCV、JXL 原生库通过 FindClass 和 GetMethodID 创建异常及 Mat 封装。
-keep class org.opencv.core.CvException { <init>(java.lang.String); }
-keep class org.opencv.core.MatOfInt { <init>(long); }
-keep class com.awxkee.jxlcoder.LockPixelsException { <init>(); }
-keep class com.awxkee.jxlcoder.InvalidCompressionOptionException { <init>(); }
-keep class com.awxkee.jxlcoder.InvalidImageSizeException { <init>(java.lang.String); }
-keep class com.awxkee.jxlcoder.JXLCoderCompressionException { <init>(); }
-keep class com.awxkee.jxlcoder.InvalidJXLException { <init>(); }
-keep class com.awxkee.jxlcoder.InvalidColorSpaceException { <init>(); }

# Woodstox 的可选 OSGi 构建注解（provided，RuntimeInvisibleAnnotations），不参与 Android 服务发现。
-dontwarn aQute.bnd.annotation.spi.ServiceProvider

# META-INF/services 的文件名与内容都是类名。目录 JSON 和 hand-gesture 由 Java resources 原样打包。
-keep,allowoptimization class javax.xml.stream.XMLEventFactory
-keep,allowoptimization class javax.xml.stream.XMLInputFactory
-keep,allowoptimization class javax.xml.stream.XMLOutputFactory
-keep,allowoptimization class org.codehaus.stax2.validation.XMLValidationSchemaFactory
-keep,allowoptimization interface com.ctc.wstx.shaded.msv.relaxng_datatype.DatatypeLibraryFactory
-keep,allowoptimization class com.ctc.wstx.stax.WstxEventFactory { public <init>(); }
-keep,allowoptimization class com.ctc.wstx.stax.WstxInputFactory { public <init>(); }
-keep,allowoptimization class com.ctc.wstx.stax.WstxOutputFactory { public <init>(); }
-keep,allowoptimization class com.ctc.wstx.dtd.DTDSchemaFactory { public <init>(); }
-keep,allowoptimization class com.ctc.wstx.msv.RelaxNGSchemaFactory { public <init>(); }
-keep,allowoptimization class com.ctc.wstx.msv.W3CSchemaFactory { public <init>(); }
-keep,allowoptimization class com.ctc.wstx.shaded.msv_core.datatype.xsd.ngimpl.DataTypeLibraryImpl { public <init>(); }
-keep,allowoptimization interface kotlinx.coroutines.CoroutineExceptionHandler
-keep,allowoptimization interface kotlinx.coroutines.internal.MainDispatcherFactory
-keep,allowoptimization class kotlinx.coroutines.android.AndroidExceptionPreHandler { public <init>(); }
-keep,allowoptimization class kotlinx.coroutines.android.AndroidDispatcherFactory { public <init>(); }
