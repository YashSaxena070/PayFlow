// Shared account helpers: the country list and the password strength hint used at sign-up and password change.

export const COUNTRIES: [string, string][] = [
  ['IN', 'India'],
  ['US', 'United States'],
  ['GB', 'United Kingdom'],
  ['SG', 'Singapore'],
  ['AE', 'United Arab Emirates'],
  ['AU', 'Australia'],
  ['CA', 'Canada'],
  ['DE', 'Germany'],
  ['FR', 'France'],
  ['NL', 'Netherlands'],
  ['IE', 'Ireland'],
  ['ES', 'Spain'],
  ['IT', 'Italy'],
  ['SE', 'Sweden'],
  ['JP', 'Japan'],
  ['MY', 'Malaysia'],
  ['ID', 'Indonesia'],
  ['BR', 'Brazil'],
  ['MX', 'Mexico'],
  ['ZA', 'South Africa'],
];

export const MIN_PASSWORD = 10;

/** Length-first strength estimate, matching the server's NIST-style policy (at least 10 characters, no common passwords). */
export function passwordStrength(password: string): { score: 0 | 1 | 2 | 3 | 4; label: string } {
  if (!password) return { score: 0, label: '' };
  if (password.length < MIN_PASSWORD) return { score: 1, label: `At least ${MIN_PASSWORD} characters` };
  const variety = [/[a-z]/, /[A-Z]/, /\d/, /[^A-Za-z0-9]/].filter((re) => re.test(password)).length;
  if (password.length >= 16 || (password.length >= 12 && variety >= 3)) return { score: 4, label: 'Strong' };
  if (password.length >= 12 || variety >= 3) return { score: 3, label: 'Good' };
  return { score: 2, label: 'Fair — longer is stronger' };
}

const COUNTRY_CURRENCY: Record<string, string> = {
  IN: 'INR', US: 'USD', GB: 'GBP', SG: 'SGD', AE: 'AED', AU: 'AUD', CA: 'CAD', SE: 'SEK', JP: 'JPY', MY: 'MYR',
  ID: 'IDR', BR: 'BRL', MX: 'MXN', ZA: 'ZAR', NZ: 'NZD', CH: 'CHF', NO: 'NOK', DK: 'DKK', PL: 'PLN', HK: 'HKD',
};
const EUROZONE = ['AT', 'BE', 'CY', 'DE', 'EE', 'ES', 'FI', 'FR', 'GR', 'HR', 'IE', 'IT', 'LT', 'LU', 'LV', 'MT', 'NL', 'PT', 'SI', 'SK'];

/** The local currency of a business's country, or null when the country is not set or not known. */
export function currencyForCountry(countryCode: string | null | undefined): string | null {
  if (!countryCode) return null;
  const code = countryCode.toUpperCase();
  return COUNTRY_CURRENCY[code] ?? (EUROZONE.includes(code) ? 'EUR' : null);
}
