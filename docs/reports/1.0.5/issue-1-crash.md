# Fix report: release APK crash on launch

## Error

The minified release APK immediately exited when opened, while the debug build started normally. The captured exception was:

```text
FATAL EXCEPTION: main
Process: com.malerupt.schedule
java.lang.RuntimeException: Unable to start activity
Caused by: java.lang.IllegalStateException: TypeToken must be created with a type argument:
When using code shrinkers (ProGuard, R8, ...) make sure that generic signatures are preserved.
    at B1.a.<init>(SourceFile:10)
    at C2.B.<init>(Unknown Source:34)
    at B2.f.c(Unknown Source:104)
    at D1.m.getValue(Unknown Source:20)
    at ru.kgcollege.shoulder.MainActivity.onCreate(Unknown Source:17)
```

The relevant captured excerpt is preserved in [crash-log.txt](crash-log.txt).

## Cause

R8 removed generic `Signature` metadata used at runtime by Gson `TypeToken` subclasses.

## Fix

Release ProGuard rules retain the `Signature` attribute and Gson `TypeToken` classes/subclasses. The minified release APK was rebuilt and its signature verified.

