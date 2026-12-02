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

package com.android.tools.metalava.doc.annotationhandlers

import com.android.tools.metalava.ARG_DEVICE_POLICY_HISTORY
import com.android.tools.metalava.ARG_ENHANCE_DOCUMENTATION
import com.android.tools.metalava.DriverTest
import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin
import com.android.tools.metalava.api.docplugin.AnnotationDocSession
import com.android.tools.metalava.api.docplugin.DocLookupContext
import com.android.tools.metalava.api.docplugin.DocOutputSink
import com.android.tools.metalava.api.docplugin.DocPlacement
import com.android.tools.metalava.api.docplugin.DocPluginInitContext
import com.android.tools.metalava.api.docplugin.DocPluginSpi
import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.testing.java
import org.junit.Test

/**
 * Tests verifying that loading an external `android.devicepolicy` plugin suppresses the temporary
 * built-in [DevicePolicyDocPlugin] runtime so Android can migrate without cross-repo topics.
 */
class BuiltInDevicePolicyPluginOverrideTest : DriverTest() {

    private fun markerPlugin(pluginId: String, marker: String): AnnotationDocPlugin =
        object : AnnotationDocPlugin {
            override val id: String = pluginId
            override val spiVersion: Int = DocPluginSpi.SPI_VERSION
            override val supportedAnnotations: Set<String> =
                setOf(DevicePolicyDocPlugin.STRING_POLICY_DEFINITION)

            override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                object : AnnotationDocSession {
                    override fun process(
                        annotation: ApiAnnotation,
                        target: ApiItem,
                        context: DocLookupContext,
                        sink: DocOutputSink,
                    ) {
                        sink.append(marker, DocPlacement.MAIN)
                    }
                }
        }

    private fun policySources() =
        arrayOf(
            PolicyDefinitionAnnotationTestFiles.ANDROID_MANIFEST_SOURCE,
            PolicyDefinitionAnnotationTestFiles.DEVICE_POLICY_MANAGER_SOURCE,
            PolicyDefinitionAnnotationTestFiles.POLICY_DEFINITION_SOURCE,
            java(
                """
                    package test.pkg;
                    $POLICY_IMPORTS

                    public class TestPolicy {
                        $POLICY_DEFINES
                        /** A test policy. */
                        @StringPolicyDefinition(
                            base = @PolicyDefinition(
                                allowedScopes = {SCOPE_DEVICE},
                                affectedResource = RESOURCE_DEVICE_WIDE,
                                allowedDpcTypes = @AllowedDpcTypes(
                                    deviceOwner = ALLOWED,
                                    managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                    managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                    profileOwnerOnUser0 = DISALLOWED,
                                    fullUserProfileOwner = DISALLOWED
                                )
                            )
                        )
                        public static final String POLICY_FIELD = "";
                    }
                """
            ),
        )

    @Test
    fun `external android devicepolicy plugin suppresses built-in plugin`() {
        check(
            sourceFiles = policySources(),
            docPlugins =
                listOf(
                    markerPlugin(DevicePolicyDocPlugin.PLUGIN_ID, "<p>External policy doc.</p>")
                ),
            checkCompilation = true,
            docStubs = true,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class TestPolicy {
                            public TestPolicy() { throw new RuntimeException("Stub!"); }
                            /**
                             * A test policy.
                             * <br>
                             * <p>External policy doc.</p>
                             */
                            public static final java.lang.String POLICY_FIELD = "";
                            }
                        """
                    )
                ),
        )
    }

    @Test
    fun `external plugin with different id keeps built-in devicepolicy plugin active`() {
        check(
            sourceFiles = policySources(),
            docPlugins = listOf(markerPlugin("test.other", "<p>Other plugin doc.</p>")),
            checkCompilation = true,
            docStubs = true,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class TestPolicy {
                            public TestPolicy() { throw new RuntimeException("Stub!"); }
                            /**
                             * A test policy.
                             * <br>
                             * <table>
                             *  <tr>
                             *    <th colspan="2">Policy details</th>
                             *  </tr>
                             *  <tr>
                             *    <td>Settable by</td>
                             *    <td>
                             *      <p>This policy can be set with scope <code>Device</code> by the following DPC types:
                             *      <ul>
                             *          <li>Device Owner</li>
                             *      </ul>
                             *      </p>
                             *    </td>
                             *  </tr>
                             *  <tr>
                             *    <td>Resources affected</td>
                             *    <td>This policy takes effect device-wide, so it affects all users.</td>
                             *  </tr>
                             *  <tr>
                             *    <td>Policy value</td>
                             *    <td>
                             *      <code>String</code> with the following restrictions:
                             *      <ul>
                             *        <li>No empty string allowed</li>
                             *        <li>No unprintable characters allowed</li>
                             *        <li>No pure whitespace allowed</li>
                             *        <li>No unstripped string allowed</li>
                             *      </ul>
                             *    </td>
                             *  </tr>
                             * </table>
                             * See also: {@link android.app.admin.DevicePolicyManager#setPolicy DevicePolicyManager.setPolicy}, {@link android.app.admin.DevicePolicyManager#getPolicy DevicePolicyManager.getPolicy}
                             * <br>
                             * <p>Other plugin doc.</p>
                             */
                            public static final java.lang.String POLICY_FIELD = "";
                            }
                        """
                    )
                ),
        )
    }

    @Test
    fun `rejects --device-policy-history when external android devicepolicy plugin is loaded`() {
        val historyFile =
            temporaryFolder.newFile("policy-history.xml").apply { writeText("<policy-changes/>") }
        check(
            sourceFiles = policySources(),
            docPlugins =
                listOf(
                    markerPlugin(DevicePolicyDocPlugin.PLUGIN_ID, "<p>External policy doc.</p>")
                ),
            extraArguments =
                arrayOf(
                    ARG_ENHANCE_DOCUMENTATION,
                    ARG_DEVICE_POLICY_HISTORY,
                    historyFile.path,
                ),
            docStubs = true,
            expectedFail =
                "Aborting: --device-policy-history cannot be used when an external " +
                    "'android.devicepolicy' doc plugin is loaded; pass --doc-plugin-option " +
                    "android.devicepolicy:history=<file> instead.",
        )
    }
}
