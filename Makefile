.PHONY: test apk release

VERSION = $(shell sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts)

test:
	./gradlew testDebugUnitTest compileReleaseKotlin

apk:
	./gradlew assembleDebug
	mkdir -p out
	cp app/build/outputs/apk/debug/app-debug.apk out/notefall-debug.apk

# Signed if the signing properties file is there (see app/build.gradle.kts), else named -unsigned.
release:
	rm -rf app/build/outputs/apk/release
	./gradlew assembleRelease
	mkdir -p out
	rm -f out/notefall-$(VERSION).apk out/notefall-$(VERSION)-unsigned.apk
	if [ -f app/build/outputs/apk/release/app-release.apk ]; then \
		cp app/build/outputs/apk/release/app-release.apk out/notefall-$(VERSION).apk; \
	else \
		cp app/build/outputs/apk/release/app-release-unsigned.apk out/notefall-$(VERSION)-unsigned.apk; \
	fi
