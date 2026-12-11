# BlazeHost family 1.16.x

This family covers Minecraft 1.16.5 through 1.19.4. The **core protocol, backend, relay and hosting flow are the same** as later families. The Minecraft GUI uses that era's `Screen` / `Button` APIs instead of 26.x `Identifier` + `extractRenderState`.

Build:

```bash
./gradlew :fabric-1.16.5:build -PincludeMinecraft=true
./gradlew :forge-1.16.5:build -PincludeMinecraft=true
```

The shared Java sources live in `common/` and are compiled separately for Fabric and Forge. Mixin targets (`PauseScreen.init`, `JoinMultiplayerScreen.init`) must be verified against that version's mappings after a first compile.
