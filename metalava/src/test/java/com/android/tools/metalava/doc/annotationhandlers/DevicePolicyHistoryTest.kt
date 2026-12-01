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
import com.android.tools.metalava.DriverTest
import com.android.tools.metalava.doc.annotationhandlers.PolicyDefinitionAnnotationTestFiles.ANDROID_MANIFEST_SOURCE
import com.android.tools.metalava.doc.annotationhandlers.PolicyDefinitionAnnotationTestFiles.DEVICE_POLICY_MANAGER_SOURCE
import com.android.tools.metalava.doc.annotationhandlers.PolicyDefinitionAnnotationTestFiles.ENUM_POLICY_DEFINITION_SOURCE
import com.android.tools.metalava.doc.annotationhandlers.PolicyDefinitionAnnotationTestFiles.POLICY_DEFINITION_SOURCE
import com.android.tools.metalava.intDefAnnotationSource
import com.android.tools.metalava.testing.java
import org.junit.Test

class DevicePolicyHistoryTest : DriverTest() {

    @Test
    fun `Test flagged change is unwound when flag is reverted`() {
        val historyXmlFile = temporaryFolder.newFile("policy-history.xml")
        historyXmlFile.writeText(
            """
                <policy-changes>
                  <policy id="POLICY_FIELD">
                    <flagged flag="android.app.admin.flags.test_flag">
                      <change field="allowedScope" previous="">USER</change>
                      <change field="allowedDpcType" previous="">PROFILE_OWNER_ON_USER_0</change>
                    </flagged>
                  </policy>
                </policy-changes>
            """
                .trimIndent()
        )

        check(
            sourceFiles =
                arrayOf(
                    ANDROID_MANIFEST_SOURCE,
                    DEVICE_POLICY_MANAGER_SOURCE,
                    POLICY_DEFINITION_SOURCE,
                    java(
                        """
                            package test.pkg;
                            $POLICY_IMPORTS

                            @Retention(RetentionPolicy.SOURCE)
                            public class TestPolicy {
                                $POLICY_DEFINES
                                /**
                                 * A test policy with multiple scopes.
                                 */
                                @StringPolicyDefinition(
                                    base = @PolicyDefinition(
                                        allowedScopes = {SCOPE_DEVICE, SCOPE_USER},
                                        affectedResource = RESOURCE_DEVICE_WIDE,
                                        requiredPermission = android.Manifest.permission.TEST,
                                        requiredCrossUserPermission = android.Manifest.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS,
                                        allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            profileOwnerOnUser0 = ALLOWED,
                                            fullUserProfileOwner = DISALLOWED
                                        ),
                                        allowedRoles = @AllowedRoles(
                                            deviceController = AllowedRoles.ALLOWED
                                        )
                                    ),
                                    validation = @StringValidation(
                                        emptyStringAllowed = true,
                                        unprintableCharactersAllowed = true,
                                        pureWhitespaceAllowed = true,
                                        unstrippedStringAllowed = true,
                                        maxLength = 100
                                    )
                                )
                                public static final String POLICY_FIELD = "";
                            }
                        """
                    ),
                ),
            extraArguments = arrayOf(ARG_DEVICE_POLICY_HISTORY, historyXmlFile.path),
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
                             * A test policy with multiple scopes.
                             * <br>
                             * <table>
                             *  <tr>
                             *    <th colspan="2">Policy details</th>
                             *  </tr>
                             *  <tr>
                             *    <td>Settable by</td>
                             *    <td>
                             *      <p>This policy can be set with scope <code>Device</code> by anyone holding {@link android.Manifest.permission#TEST android.permission.TEST} and {@link android.Manifest.permission#MANAGE_DEVICE_POLICY_ACROSS_USERS android.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS}, or the following DPC types:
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
                             *        <li>Length max 100 characters</li>
                             *      </ul>
                             *    </td>
                             *  </tr>
                             * </table>
                             * See also: {@link android.app.admin.DevicePolicyManager#setPolicy DevicePolicyManager.setPolicy}, {@link android.app.admin.DevicePolicyManager#getPolicy DevicePolicyManager.getPolicy}
                             */
                            public static final java.lang.String POLICY_FIELD = "";
                            }
                        """
                    )
                ),
        )
    }

    @Test
    fun `Test flagged enum value is unwound when flag is reverted`() {
        val historyXmlFile = temporaryFolder.newFile("policy-history.xml")
        historyXmlFile.writeText(
            """
                <policy-changes>
                  <policy id="POLICY_FIELD">
                    <flagged flag="android.app.admin.flags.test_flag">
                      <change field="enumValue" previous="">2</change>
                    </flagged>
                  </policy>
                </policy-changes>
            """
                .trimIndent()
        )

        check(
            sourceFiles =
                arrayOf(
                    ANDROID_MANIFEST_SOURCE,
                    DEVICE_POLICY_MANAGER_SOURCE,
                    POLICY_DEFINITION_SOURCE,
                    ENUM_POLICY_DEFINITION_SOURCE,
                    intDefAnnotationSource,
                    java(
                        """
                            package test.pkg;
                            $ENUM_POLICY_IMPORTS

                            @Retention(RetentionPolicy.SOURCE)
                            public class TestPolicy {
                                $POLICY_DEFINES
                                @EnumPolicyDefinition(
                                    base = @PolicyDefinition(
                                        allowedScopes = {SCOPE_USER},
                                        affectedResource = RESOURCE_DEVICE_WIDE,
                                        requiredPermission = android.Manifest.permission.TEST,
                                        requiredCrossUserPermission = android.Manifest.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS,
                                        allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            profileOwnerOnUser0 = ALLOWED,
                                            fullUserProfileOwner = DISALLOWED
                                        )
                                    ),
                                    intDef = EnumPolicyValue.class,
                                    resolutionMechanism = @EnumResolutionMechanism(custom = true),
                                    defaultValue = DEFAULT_VALUE
                                )
                                public static final int POLICY_FIELD = 1;
                            }
                        """
                    ),
                ),
            extraArguments = arrayOf(ARG_DEVICE_POLICY_HISTORY, historyXmlFile.path),
            checkCompilation = true,
            docStubs = true,
            expectedStubFiles =
                arrayOf(
                    java(
                        // TODO(b/564385816): Should unwind flag-reverted `ENUM_POLICY_VALUE_2` so
                        //  only `ENUM_POLICY_VALUE_1` remains.
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class TestPolicy {
                            public TestPolicy() { throw new RuntimeException("Stub!"); }
                            /**
                             * <table>
                             *  <tr>
                             *    <th colspan="2">Policy details</th>
                             *  </tr>
                             *  <tr>
                             *    <td>Settable by</td>
                             *    <td>
                             *      <p>This policy can be set with scope <code>User</code> by anyone holding {@link android.Manifest.permission#TEST android.permission.TEST}, or the following DPC types:
                             *      <ul>
                             *          <li>Device Owner</li>
                             *          <li>Profile Owner on User 0</li>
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
                             *      <code>Integer</code>, value is one of the following:
                             *      <ul>
                             *        <li>{@link android.processor.devicepolicy.EnumPolicyValues#ENUM_POLICY_VALUE_1} (default)</li>
                             *        <li>{@link android.processor.devicepolicy.EnumPolicyValues#ENUM_POLICY_VALUE_2}</li>
                             *      </ul>
                             *    </td>
                             *  </tr>
                             * </table>
                             * See also: {@link android.app.admin.DevicePolicyManager#setPolicy DevicePolicyManager.setPolicy}, {@link android.app.admin.DevicePolicyManager#getPolicy DevicePolicyManager.getPolicy}
                             */
                            public static final int POLICY_FIELD = 1;
                            }
                        """
                    )
                ),
        )
    }

    @Test
    fun `Test flagged list-of-enum value is unwound when flag is reverted`() {
        val historyXmlFile = temporaryFolder.newFile("policy-history.xml")
        historyXmlFile.writeText(
            """
                <policy-changes>
                  <policy id="POLICY_FIELD">
                    <flagged flag="android.app.admin.flags.test_flag">
                      <change field="enumValue" previous="">2</change>
                    </flagged>
                  </policy>
                </policy-changes>
            """
                .trimIndent()
        )

        check(
            sourceFiles =
                arrayOf(
                    ANDROID_MANIFEST_SOURCE,
                    DEVICE_POLICY_MANAGER_SOURCE,
                    POLICY_DEFINITION_SOURCE,
                    ENUM_POLICY_DEFINITION_SOURCE,
                    intDefAnnotationSource,
                    java(
                        """
                            package test.pkg;
                            $ENUM_POLICY_IMPORTS

                            @Retention(RetentionPolicy.SOURCE)
                            public class TestPolicy {
                                $POLICY_DEFINES
                                @ListOfEnumPolicyDefinition(
                                    base = @PolicyDefinition(
                                        allowedScopes = {SCOPE_USER},
                                        affectedResource = RESOURCE_DEVICE_WIDE,
                                        requiredPermission = android.Manifest.permission.TEST,
                                        requiredCrossUserPermission = android.Manifest.permission.MANAGE_DEVICE_POLICY_ACROSS_USERS,
                                        allowedDpcTypes = @AllowedDpcTypes(
                                            deviceOwner = ALLOWED,
                                            managedProfileOwnerOfOrganizationOwnedDevice = DISALLOWED,
                                            managedProfileOwnerOfPersonalOwnedDevice = DISALLOWED,
                                            profileOwnerOnUser0 = ALLOWED,
                                            fullUserProfileOwner = DISALLOWED
                                        )
                                    ),
                                    intDef = EnumPolicyValue.class,
                                    emptyListAllowed = true,
                                    resolutionMechanism = @ListResolutionMechanism(custom = true),
                                    maxListLength = 10
                                )
                                public static final int POLICY_FIELD = 1;
                            }
                        """
                    ),
                ),
            extraArguments = arrayOf(ARG_DEVICE_POLICY_HISTORY, historyXmlFile.path),
            checkCompilation = true,
            docStubs = true,
            expectedStubFiles =
                arrayOf(
                    java(
                        // TODO(b/564385816): Should unwind flag-reverted `ENUM_POLICY_VALUE_2` so
                        //  only `ENUM_POLICY_VALUE_1` remains.
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class TestPolicy {
                            public TestPolicy() { throw new RuntimeException("Stub!"); }
                            /**
                             * <table>
                             *  <tr>
                             *    <th colspan="2">Policy details</th>
                             *  </tr>
                             *  <tr>
                             *    <td>Settable by</td>
                             *    <td>
                             *      <p>This policy can be set with scope <code>User</code> by anyone holding {@link android.Manifest.permission#TEST android.permission.TEST}, or the following DPC types:
                             *      <ul>
                             *          <li>Device Owner</li>
                             *          <li>Profile Owner on User 0</li>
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
                             *      <code>List<Integer></code> with the following restrictions:
                             *      <ul>
                             *        <li>Length max 10 items</li>
                             *        <li>Each element is one of the following:
                             *          <ul>
                             *            <li>{@link android.processor.devicepolicy.EnumPolicyValues#ENUM_POLICY_VALUE_1}</li>
                             *            <li>{@link android.processor.devicepolicy.EnumPolicyValues#ENUM_POLICY_VALUE_2}</li>
                             *          </ul></li>
                             *      </ul>
                             *    </td>
                             *  </tr>
                             * </table>
                             * See also: {@link android.app.admin.DevicePolicyManager#setPolicy DevicePolicyManager.setPolicy}, {@link android.app.admin.DevicePolicyManager#getPolicy DevicePolicyManager.getPolicy}
                             */
                            public static final int POLICY_FIELD = 1;
                            }
                        """
                    )
                ),
        )
    }
}
