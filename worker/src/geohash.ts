const BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz";

export function encodeGeoHash(latitude: number, longitude: number, precision: number = 7): string {
  const clampedLat = Math.max(-90, Math.min(90, latitude));
  const clampedLng = Math.max(-180, Math.min(180, longitude));
  const targetLen = Math.max(1, Math.min(12, Math.floor(precision)));

  let latMin = -90.0;
  let latMax = 90.0;
  let lngMin = -180.0;
  let lngMax = 180.0;

  let isEvenBit = true;
  let bit = 0;
  let ch = 0;
  let result = "";

  while (result.length < targetLen) {
    if (isEvenBit) {
      const mid = (lngMin + lngMax) / 2.0;
      if (clampedLng >= mid) {
        ch |= 1 << (4 - bit);
        lngMin = mid;
      } else {
        lngMax = mid;
      }
    } else {
      const mid = (latMin + latMax) / 2.0;
      if (clampedLat >= mid) {
        ch |= 1 << (4 - bit);
        latMin = mid;
      } else {
        latMax = mid;
      }
    }
    isEvenBit = !isEvenBit;
    if (bit < 4) {
      bit++;
    } else {
      result += BASE32[ch];
      bit = 0;
      ch = 0;
    }
  }
  return result;
}
