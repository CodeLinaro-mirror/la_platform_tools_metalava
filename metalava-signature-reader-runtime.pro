# Copyright (C) 2026 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

# Keep rules for pre-shrinking metalava-signature-reader-runtime into a minimal
# classfile jar for CTS signature tests.
#
# Only TextSignatureStreamProvider (discovered via ServiceLoader by
# SignatureReader for streamClasses/streamEnrichedDelta) is kept as an entry
# point; eager Codebase parsing and everything else in metalava-model,
# metalava-model-text, and metalava-reporter not reachable from it is removed.

-keep class com.android.tools.metalava.model.text.TextSignatureStreamProvider {
    public <init>();
    public *;
}

# Preserve debug and metadata attributes needed for readable stack traces and
# Kotlin/Java interoperability.
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,Exceptions,RuntimeVisibleAnnotations

# Shrink only: keep bytecode unoptimized and unobfuscated so stack traces and
# runtime semantics match the unshrunk libraries on both ART and host JVMs.
-dontoptimize
-dontobfuscate
