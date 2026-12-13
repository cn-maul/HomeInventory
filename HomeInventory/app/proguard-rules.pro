# 应用不使用反射、序列化或 JNI，无需额外保留规则。
# ViewBinding、SQLiteOpenHelper 与 AndroidX 组件均由各自 consumer rules 覆盖。
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
