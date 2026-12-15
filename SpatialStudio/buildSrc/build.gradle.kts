// Applied development scripts see the buildSrc classloader, not the app's plugin classpath.
plugins { `java-library` }
repositories { google(); mavenCentral() }
dependencies {
    api("com.android.tools.build:gradle-api:${libs.versions.agp.get()}")
}
