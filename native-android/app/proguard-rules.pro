# Release builds use R8 with the optimized Android default rules.
# Keep this file free of -dontobfuscate, -dontshrink, and -dontoptimize.
# Samsung Install Referrer is reached through reflection because its official
# library instructions/artifact require Samsung Developer sign-in.
-keep class com.sec.android.app.samsungapps.installreferrer.api.** { *; }

# Add only narrowly-scoped keep rules if a future runtime-reflection requirement is proven.
