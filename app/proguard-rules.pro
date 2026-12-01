# WireGuard tunnel library (native Go backend) must not be shrunk away.
-keep class com.wireguard.** { *; }
-keep class com.wireguard.android.backend.** { *; }
-keep class com.wireguard.config.** { *; }
-keep class com.wireguard.crypto.** { *; }
