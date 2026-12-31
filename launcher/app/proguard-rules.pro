# libadb discovers the public Conscrypt provider and exporter via reflection.
-keep class org.conscrypt.OpenSSLProvider { public <init>(); }
-keep class org.conscrypt.Conscrypt {
    public static byte[] exportKeyingMaterial(javax.net.ssl.SSLSocket, java.lang.String, byte[], int);
}
