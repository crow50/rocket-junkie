// What counts as one place for a forecast (issue #16): coordinates within a kilometre of each other. A pad and a landing zone
// (a booster's landing site, or the tower Starship returns to) that close share one forecast, one fetch and one stored row. Done
// by distance, not by rounding coordinates to a grid, because a grid splits two points that are metres apart when a cell edge
// falls between them. A kilometre is well inside the services' own grids (the Service's is 2.5 km).

export const SAME_PLACE_KM = 1;

/** A pair of coordinates that can be a place: finite numbers on the globe. */
export function isPlace(latitude: number, longitude: number): boolean {
  return Number.isFinite(latitude) && Number.isFinite(longitude) && Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180;
}

/** Great-circle distance in kilometres (haversine). */
export function distanceKm(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const rad = Math.PI / 180;
  const dLat = (lat2 - lat1) * rad;
  const dLon = (lon2 - lon1) * rad;
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(lat1 * rad) * Math.cos(lat2 * rad) * Math.sin(dLon / 2) ** 2;
  return 2 * 6371 * Math.asin(Math.min(1, Math.sqrt(a)));
}

/** The closest of [places] to the coordinates, if one is within [SAME_PLACE_KM]: the same place. */
export function samePlace<T extends { latitude: number; longitude: number }>(places: T[], latitude: number, longitude: number): T | undefined {
  let best: T | undefined;
  let bestKm = SAME_PLACE_KM;
  for (const p of places) {
    const km = distanceKm(p.latitude, p.longitude, latitude, longitude);
    if (km <= bestKm) {
      best = p;
      bestKm = km;
    }
  }
  return best;
}

/** The key a new place is stored under: its first coordinates, to the four decimals the services allow (about 10 m). */
export const placeKey = (latitude: number, longitude: number): string => `${latitude.toFixed(4)},${longitude.toFixed(4)}`;
