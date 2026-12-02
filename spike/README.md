# Spike harness

This directory is not a Gradle module and must not be imported by android/ or vendor/fsb/.

No device is required. Nothing here is a phone install.

```
node spike/run.mjs
node spike/run.mjs --fixture views
node spike/page/serve.mjs
node spike/check.mjs
node --test spike/test/skeleton.test.mjs spike/test/measurements.test.mjs spike/test/boundary.test.mjs
```
