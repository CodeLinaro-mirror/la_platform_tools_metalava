#!/usr/bin/env bash
# Copyright (C) 2026 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

set -e

# Find the script's directory using bash parameter expansion so that external
# tools (basename, dirname, expr) are not required when running inside sbox.
prog="$0"
if [[ "${prog}" == */* ]]; then
    progdir="${prog%/*}"
else
    progdir="."
fi
progdir="$(cd "${progdir}" && pwd)"
progname="${prog##*/}"

jarfile="${progname}.jar"
jardir="${progdir}"
if [ ! -r "${jardir}/${jarfile}" ]; then
    jardir="${progdir%/*}/framework"
fi
if [ ! -r "${jardir}/${jarfile}" ]; then
    jardir="${progdir}/../lib"
fi
if [ ! -r "${jardir}/${jarfile}" ]; then
    echo "${progname}: can't find ${jarfile}"
    exit 1
fi

javaOpts=()
classpath="${jardir}/${jarfile}"

# Extract the Java arguments from the command line, appending any --extra-jars
# entries to the classpath.
while true; do
    case "$1" in
        -J*)
            javaOpts+=("${1:2}")
            ;;
        --extra-jars)
            shift
            classpath="${classpath}:$1"
            ;;
        *)
            break
            ;;
    esac
    shift
done

# Report whether stdout is a TTY via a JVM property (System.console() returns
# null on JDK 17/21 when stdin is redirected even if stdout is a TTY, and a
# JVM property avoids leaking state to child subprocesses). Also export the
# terminal width when writing directly to a TTY while avoiding external tools
# inside sbox or non-interactive builds.
if [[ -t 1 ]]; then
    stdoutIsTtyOpt="-Dmetalava.stdoutIsTty=true"
    if [[ -z "${COLUMNS:-}" ]]; then
        cols=""
        if command -v stty >/dev/null 2>&1; then
            { read -r _ cols <<< "$(stty size <&3 2>/dev/null)"; } 3<&1 || true
        fi
        if [[ ! "${cols}" =~ ^[1-9][0-9]*$ ]] && command -v tput >/dev/null 2>&1; then
            { cols="$(tput cols <&3 2>/dev/null)"; } 3<&1 || true
        fi
        if [[ "${cols}" =~ ^[1-9][0-9]*$ ]]; then
            export COLUMNS="${cols}"
        fi
    fi
else
    stdoutIsTtyOpt="-Dmetalava.stdoutIsTty=false"
fi

exec java "${stdoutIsTtyOpt}" "${javaOpts[@]}" -cp "${classpath}" com.android.tools.metalava.Driver "$@"
