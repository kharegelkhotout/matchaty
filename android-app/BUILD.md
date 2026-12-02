Matchaty native Android app (package dev.pages.matchaty.twa). Plain Java, no AndroidX.
Build: aapt2 compile/link (android-34 platform), javac -source 8, d8, zipalign, apksigner. Sign with the original khareg key (alias khareg) so installs update in place.
Live goals: functions/api/live.js (Cloudflare Pages Function, ESPN scoreboard, free).
