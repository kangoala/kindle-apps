# Eigene App: nichts umbenennen (Fehlermeldungen bleiben lesbar)
-dontobfuscate
-keep class de.bb6.trainingsbuch.** { *; }

# SMB-Bibliothek: lädt Teile per Reflexion
-keep class jcifs.** { *; }
-keep class org.bouncycastle.asn1.** { *; }
-keep class org.bouncycastle.crypto.digests.MD4Digest { *; }
-keep class org.bouncycastle.jcajce.provider.digest.MD4** { *; }
-dontwarn javax.servlet.**
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.**
-dontwarn jcifs.http.**
-dontwarn javax.naming.**
-dontwarn javax.security.auth.kerberos.**
-dontwarn org.ietf.jgss.**
-dontwarn sun.security.**
-dontwarn java.lang.invoke.**
-keep class org.bouncycastle.jcajce.provider.symmetric.AES$AESCMAC { *; }
-dontwarn javax.security.auth.**
-dontwarn javax.**
-ignorewarnings
