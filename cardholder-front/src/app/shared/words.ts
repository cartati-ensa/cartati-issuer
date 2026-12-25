const SMALL = [
  'zéro', 'un', 'deux', 'trois', 'quatre', 'cinq', 'six', 'sept', 'huit', 'neuf', 'dix', 'onze', 'douze', 'treize',
  'quatorze', 'quinze', 'seize',
];
const TENS = ['', '', 'vingt', 'trente', 'quarante', 'cinquante', 'soixante'];

function belowHundred(n: number, last: boolean): string {
  if (n < 17) return SMALL[n];
  if (n < 20) return `dix-${SMALL[n - 10]}`;
  if (n < 70) {
    const ten = TENS[Math.floor(n / 10)];
    const unit = n % 10;
    return unit === 0 ? ten : unit === 1 ? `${ten} et un` : `${ten}-${SMALL[unit]}`;
  }
  if (n < 80) return n === 71 ? 'soixante et onze' : `soixante-${belowHundred(n - 60, last)}`;
  if (n === 80) return last ? 'quatre-vingts' : 'quatre-vingt';
  return `quatre-vingt-${belowHundred(n - 80, last)}`;
}

/** « cents » et « quatre-vingts » perdent leur s devant « mille » : last = rien ne suit dans le nombre. */
function belowThousand(n: number, last: boolean): string {
  const hundreds = Math.floor(n / 100);
  const rest = n % 100;
  if (hundreds === 0) return belowHundred(rest, last);
  const head = hundreds === 1 ? 'cent' : `${SMALL[hundreds]} cent${rest === 0 && last ? 's' : ''}`;
  return rest === 0 ? head : `${head} ${belowHundred(rest, last)}`;
}

function integer(n: number): string {
  if (n === 0) return SMALL[0];
  const millions = Math.floor(n / 1_000_000);
  const thousands = Math.floor(n / 1000) % 1000;
  const rest = n % 1000;
  return [
    millions ? `${belowThousand(millions, true)} million${millions > 1 ? 's' : ''}` : '',
    thousands === 1 ? 'mille' : thousands ? `${belowThousand(thousands, false)} mille` : '',
    rest ? belowThousand(rest, true) : '',
  ].filter(Boolean).join(' ');
}

/** 16050 → « cent soixante dirhams et cinquante centimes », comme sur un chèque. Montants jusqu'à 999 millions. */
export function inWords(cents: number): string {
  const dirhams = Math.floor(cents / 100);
  const rest = cents % 100;
  const small = rest ? `${integer(rest)} centime${rest > 1 ? 's' : ''}` : '';
  if (dirhams === 0 && small) return small;
  const of = dirhams >= 1_000_000 && dirhams % 1_000_000 === 0 ? 'de ' : '';
  return `${integer(dirhams)} ${of}dirham${dirhams > 1 ? 's' : ''}${small ? ` et ${small}` : ''}`;
}
