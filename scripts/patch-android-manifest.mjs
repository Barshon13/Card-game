import fs from 'node:fs';
import path from 'node:path';

const manifestPath = path.resolve(
  process.cwd(),
  'android/app/src/main/AndroidManifest.xml'
);

if (!fs.existsSync(manifestPath)) {
  throw new Error(`AndroidManifest.xml not found at: ${manifestPath}`);
}

let xml = fs.readFileSync(manifestPath, 'utf8');

// 1. Lock .MainActivity orientation to sensorLandscape
const activityRegex = /<activity\b[^>]*android:name="[^"]*\.MainActivity"[^>]*>/s;
if (!activityRegex.test(xml)) {
  throw new Error('Could not locate .MainActivity in AndroidManifest.xml');
}

xml = xml.replace(activityRegex, (tag) => {
  if (/android:screenOrientation="[^"]*"/.test(tag)) {
    return tag.replace(
      /android:screenOrientation="[^"]*"/,
      'android:screenOrientation="sensorLandscape"'
    );
  }
  return tag.replace(/>$/, ' android:screenOrientation="sensorLandscape">');
});

// 2. Inject required Internet, Wi-Fi, Bluetooth, Nearby & Location permissions
const permissions = [
  'android.permission.INTERNET',
  'android.permission.ACCESS_WIFI_STATE',
  'android.permission.CHANGE_WIFI_STATE',
  'android.permission.BLUETOOTH',
  'android.permission.BLUETOOTH_ADMIN',
  'android.permission.BLUETOOTH_ADVERTISE',
  'android.permission.BLUETOOTH_CONNECT',
  'android.permission.BLUETOOTH_SCAN',
  'android.permission.NEARBY_WIFI_DEVICES',
  'android.permission.ACCESS_FINE_LOCATION',
];

const missingLines = permissions
  .filter((perm) => !xml.includes(`android:name="${perm}"`))
  .map((perm) => `    <uses-permission android:name="${perm}" />`);

if (missingLines.length > 0) {
  xml = xml.replace('</manifest>', `${missingLines.join('\n')}\n</manifest>`);
}

fs.writeFileSync(manifestPath, xml, 'utf8');
console.log(
  `Patched AndroidManifest.xml successfully (sensorLandscape + ${permissions.length} permissions verified).`
);
