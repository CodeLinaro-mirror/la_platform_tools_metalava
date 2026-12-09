/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.tools.metalava.api.model

/**
 * Opt-in marker restricting external implementation of Metalava's read-only model API interfaces.
 *
 * Callers may freely read and traverse all `:metalava-api-model` interfaces without opting in.
 * External implementations are unsupported so new read-only properties and methods can be added
 * without breaking callers.
 */
@RequiresOptIn(
    message = "Implementing Metalava model API interfaces outside Metalava is unsupported.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
annotation class InternalMetalavaModelApi
