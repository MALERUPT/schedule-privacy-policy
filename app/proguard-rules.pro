# Gson uses the generic signature of TypeToken subclasses at runtime.
-keepattributes Signature
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Gson reads API response models reflectively; retain model fields and annotations in release builds.
-keep class ru.kgcollege.shoulder.data.TeacherList { *; }
-keep class ru.kgcollege.shoulder.data.GroupList { *; }
-keep class ru.kgcollege.shoulder.data.ClassroomDto { *; }
-keep class ru.kgcollege.shoulder.data.ClassroomList { *; }
-keep class ru.kgcollege.shoulder.data.ScheduleResponse { *; }
-keep class ru.kgcollege.shoulder.data.LessonDto { *; }
