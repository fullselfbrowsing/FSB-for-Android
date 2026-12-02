# Spike harness

This directory is not a Gradle module and must not be imported by android/ or vendor/fsb/.

No device is required. Nothing here is a phone install.

```
node spike/run.mjs --fixture views
node spike/page/serve.mjs
node --test spike/test/skeleton.test.mjs
```
