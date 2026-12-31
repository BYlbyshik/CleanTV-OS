# libadb discovers the public Conscrypt provider and exporter via reflection.
-keep class org.conscrypt.OpenSSLProvider { public <init>(); }
-keep class org.conscrypt.Conscrypt {
    public static byte[] exportKeyingMaterial(javax.net.ssl.SSLSocket, java.lang.String, byte[], int);
}
# apksig discovers ASN.1 fields, types and parameterized element classes at runtime.
# Stripping the metadata breaks signature verification in minified builds.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep class com.android.apksig.** { *; }
-keep interface com.android.apksig.** { *; }
