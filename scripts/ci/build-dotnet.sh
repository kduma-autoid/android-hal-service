#!/usr/bin/env bash
# Test the managed and native facades, then build the MAUI app from the actual NuGet package.
set -euo pipefail
cd "$(dirname "$0")/../.."
root=$PWD
version=$(sed -n 's/^projectVersion=//p' gradle.properties)
code=$(sed -n 's/^projectVersionCode=//p' gradle.properties)
scripts/ci/stage-mobile-sdk.sh :clients:dotnet:native:assembleRelease :clients:dotnet:native:testDebugUnitTest

cd clients/dotnet
staging="$root/build/registry-staging/dev/duma/android/hal"
packages="$root/build/dotnet"
mkdir -p build/runtime "$packages" "$root/build/mobile-examples"
printf '%s\n' "$version" > build/version.txt
for name in hal-client hal-client-aidl hal-client-contract; do
  cp "$staging/$name/$version/$name-$version.aar" "build/runtime/$name.aar"
done
for name in hal-client-core hal-client-routing hal-routing-core; do
  cp "$staging/$name/$version/$name-$version.jar" "build/runtime/$name.jar"
done
# Only the Java-facing ABI is an input to the C# binding generator. Ship the whole AAR at runtime.
python3 - <<'PY'
import io, zipfile
with zipfile.ZipFile('native/build/outputs/aar/native-release.aar') as aar, \
     zipfile.ZipFile(io.BytesIO(aar.read('classes.jar'))) as classes, \
     zipfile.ZipFile('build/api.jar', 'w') as abi:
    for name in ('DotnetCallback', 'DotnetHandle', 'DotnetHalClient'):
        path = 'dev/duma/android/hal/dotnet/' + name + '.class'
        abi.writestr(classes.getinfo(path), classes.read(path))
PY

dotnet run -c Release --project tests
dotnet run -c Release --project config-tests
dotnet build -c Release buildTasks
find "$packages" -maxdepth 1 -name 'KDuma.AutoId.Hal.Client.*.nupkg' -delete
dotnet pack src/Client.csproj -c Release -p:Version="$version" -p:PackageOutputPath="$packages"
python3 -I "$root/scripts/ci/reproducible-nuget.py" "$packages/KDuma.AutoId.Hal.Client.$version.nupkg"

# Isolate the consumer cache: an earlier build of the same version must never win over this checkout.
export NUGET_PACKAGES="$PWD/build/consumer-cache"
rm -rf "$NUGET_PACKAGES/kduma.autoid.hal.client"
props=(-p:HalSdkVersion="$version" -p:ApplicationVersion="$code" -p:HalMavenUrl="file://$root/build/registry-staging")
dotnet restore example --force --source "$packages" --source https://api.nuget.org/v3/index.json "${props[@]}"
cmp "$packages/KDuma.AutoId.Hal.Client.$version.nupkg" \
    "$NUGET_PACKAGES/kduma.autoid.hal.client/$version/kduma.autoid.hal.client.$version.nupkg"
dotnet build example --no-restore -c Release "${props[@]}"
cp example/bin/Release/net10.0-android/dev.duma.android.hal.example.maui.apk "$root/build/mobile-examples/maui.apk"
