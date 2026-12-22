// Atlas Banque, application porteur de démonstration (CFL-48).
// Servie par le Nginx de la VM sous /porteur/ (même origine que /api/), ou en local via serve.py.
// Le JWT reste uniquement en mémoire, jamais dans localStorage/sessionStorage, et il est effacé à la
// déconnexion. Les codes et les mots de passe ne sont jamais journalisés.

const POLL_MS = 3000;
const OTP_LIFETIME_S = 300; // durée d'un code côté émetteur : sert seulement à placer le soleil
const SUN_TOP = 38;
const SUN_BOTTOM = 116; // juste derrière la crête : il disparaît quand le code expire

let jwt = null;
let session = 0; // change à chaque connexion/déconnexion : une réponse en retard est alors ignorée
let polling = false;
let pollTimer = null;
let tickTimer = null;
let clockOffset = 0; // heure du serveur - heure de l'appareil (un téléphone mal réglé masquait les codes)
let pending = [];
let firstLogin = null; // identifiants provisoires, gardés le temps de choisir le mot de passe définitif
const cards = new Map(); // transactionId -> carte affichée : on met à jour, on ne reconstruit pas

const el = (id) => document.getElementById(id);
const money = new Intl.NumberFormat('fr-FR', { style: 'currency', currency: 'MAD', currencyDisplay: 'code' });
const formatAmount = (cents) => money.format(cents / 100);
const serverNow = () => Date.now() + clockOffset;

// ---------- Connexion ----------

function postLogin(phoneNumber, password) {
  return fetch('/api/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ phoneNumber, password }),
  });
}

async function errorCode(res) {
  try {
    return (await res.json()).code || null;
  } catch (e) {
    return null;
  }
}

/** Message selon la vraie cause : un compte bloqué ou une panne n'est pas un mauvais mot de passe. */
async function loginErrorMessage(res) {
  if (res.status === 429) return 'Trop de tentatives. Réessayez dans une minute.';
  if (res.status === 403 && (await errorCode(res)) === 'ACCOUNT_BLOCKED') {
    return 'Votre compte est bloqué. Contactez votre agence.';
  }
  if (res.status === 400 || res.status === 401) {
    return 'Téléphone ou mot de passe incorrect. Après 5 erreurs, le compte est bloqué.';
  }
  return 'La banque ne répond pas. Réessayez dans un instant.';
}

async function login(event) {
  event.preventDefault();
  const phoneNumber = el('phone').value.replace(/\s/g, '');
  const password = el('password').value;
  if (!phoneNumber || !password) {
    el('login-error').textContent = 'Saisissez votre téléphone et votre mot de passe.';
    el(phoneNumber ? 'password' : 'phone').focus();
    return;
  }
  el('login-error').textContent = '';
  // Bouton désactivé pendant l'envoi : un double clic consommait deux des cinq essais
  busy('login-btn', 'Connexion…');
  try {
    const res = await postLogin(phoneNumber, password);
    if (!res.ok) {
      el('login-error').textContent = await loginErrorMessage(res);
      return;
    }
    const body = await res.json();
    if (body.passwordChangeRequired) {
      firstLogin = { phoneNumber, password, token: body.token };
      showGate('change');
      return;
    }
    openSpace(body);
  } catch (e) {
    el('login-error').textContent = 'Connexion impossible. Vérifiez votre réseau.';
  } finally {
    ready('login-btn');
  }
}

function openSpace(body) {
  el('password').value = '';
  if (body.role !== 'CLIENT') {
    showGate('login');
    el('login-error').textContent = "Ce compte n'est pas un compte client de la banque.";
    return;
  }
  jwt = body.token; // conservé en mémoire uniquement
  session += 1;
  firstLogin = null;
  el('login-view').hidden = true;
  el('otp-view').hidden = false;
  el('logout-btn').hidden = false;
  el('otp-title').focus();
  render();
  refresh();
  pollTimer = setInterval(() => { if (!document.hidden) refresh(); }, POLL_MS);
  tickTimer = setInterval(render, 1000);
}

// ---------- Premier mot de passe ----------

const RULES = {
  length: (v) => v.length >= 10,
  lower: (v) => /[a-z]/.test(v),
  upper: (v) => /[A-Z]/.test(v),
  digit: (v) => /\d/.test(v),
};

function checkRules() {
  const value = el('new-password').value;
  document.querySelectorAll('[data-rule]').forEach((li) => li.classList.toggle('ok', RULES[li.dataset.rule](value)));
  return Object.values(RULES).every((rule) => rule(value));
}

async function changePassword(event) {
  event.preventDefault();
  const newPassword = el('new-password').value;
  if (!checkRules()) {
    el('change-error').textContent = 'Le mot de passe ne respecte pas encore toutes les règles.';
    return;
  }
  if (newPassword === firstLogin.password) {
    el('change-error').textContent = 'Choisissez un mot de passe différent du provisoire.';
    return;
  }
  el('change-error').textContent = '';
  busy('change-btn', 'Enregistrement…');
  try {
    const res = await fetch('/api/auth/change-password', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'Authorization': 'Bearer ' + firstLogin.token },
      body: JSON.stringify({ currentPassword: firstLogin.password, newPassword }),
    });
    if (res.status === 401) {
      showGate('login');
      el('login-error').textContent = 'Le délai est dépassé, reconnectez-vous.';
      return;
    }
    if (!res.ok) {
      el('change-error').textContent = 'Mot de passe non enregistré. Réessayez dans un instant.';
      return;
    }
    const again = await postLogin(firstLogin.phoneNumber, newPassword);
    if (again.ok) {
      openSpace(await again.json());
      showGate('login', false);
    } else {
      showGate('login');
      el('login-error').textContent = 'Mot de passe enregistré. Connectez-vous avec le nouveau.';
    }
  } catch (e) {
    el('change-error').textContent = 'Connexion impossible. Vérifiez votre réseau.';
  } finally {
    ready('change-btn');
  }
}

/** Affiche le formulaire de connexion ou celui du premier mot de passe. */
function showGate(step, focus = true) {
  const change = step === 'change';
  el('login-form').hidden = change;
  el('change-form').hidden = !change;
  el('password').value = '';
  el('new-password').value = '';
  el('login-error').textContent = '';
  el('change-error').textContent = '';
  checkRules();
  if (!change) firstLogin = null;
  if (focus) el(change ? 'new-password' : 'phone').focus();
}

// ---------- Paiements en attente ----------

async function refresh() {
  if (!jwt || polling) return;
  const mine = session;
  polling = true;
  try {
    const res = await fetch('/api/v1/cardholder/authorizations/pending-otp', {
      headers: { 'Authorization': 'Bearer ' + jwt },
      cache: 'no-store',
    });
    if (mine !== session) return;
    if (res.status === 401 || res.status === 403) {
      logout('Votre session a expiré, reconnectez-vous.');
      return;
    }
    if (!res.ok) {
      status('down', 'La banque ne répond pas, nouvel essai…');
      return;
    }
    const list = await res.json();
    if (mine !== session) return; // déconnexion pendant la requête : on n'affiche plus aucun code
    const serverDate = Date.parse(res.headers.get('Date') || '');
    if (!Number.isNaN(serverDate)) {
      const offset = serverDate - Date.now();
      clockOffset = Math.abs(offset) > 2000 ? offset : 0; // en dessous, c'est l'arrondi de l'en-tête
    }
    status('ok', 'Mise à jour automatique');
    pending = list;
    render();
  } catch (e) {
    if (mine === session) status('down', 'Connexion perdue, nouvel essai…');
  } finally {
    polling = false;
  }
}

function status(state, text) {
  if (el('poll-status').dataset.state === state && el('poll-text').textContent === text) return;
  el('poll-status').dataset.state = state;
  el('poll-text').textContent = text;
}

function render() {
  const now = serverNow();
  const live = pending.filter((p) => new Date(p.otpExpiresAt).getTime() > now);
  const liveIds = new Set(live.map((p) => p.transactionId));

  for (const [id, card] of cards) {
    if (liveIds.has(id)) continue;
    const expired = card.expiresAt <= now;
    card.node.remove();
    cards.delete(id);
    notice(expired
      ? `Le code du paiement de ${card.amount} a expiré. Recommencez le paiement chez le marchand.`
      : `Le paiement de ${card.amount} n'attend plus de code.`);
  }
  for (const p of live) {
    let card = cards.get(p.transactionId);
    if (!card) {
      card = createCard(p);
      cards.set(p.transactionId, card);
      el('pending-list').append(card.node);
      el('notice').hidden = true;
      el('announce').textContent = `Nouveau paiement de ${card.amount} à confirmer.`;
    }
    card.expiresAt = new Date(p.otpExpiresAt).getTime();
    updateCard(card, now);
  }
  el('empty').hidden = live.length > 0;
  document.title = live.length ? `(${live.length}) À confirmer | Atlas Banque` : 'Atlas Banque';
}

function createCard(p) {
  const node = el('pending-item').content.firstElementChild.cloneNode(true);
  const amount = formatAmount(p.amountCents);
  node.querySelector('.amount').textContent = amount;
  node.querySelector('.card').textContent = 'Carte ' + p.maskedPan.slice(0, 4) + ' •••• ' + p.maskedPan.slice(-4);
  showCode(node.querySelector('.code'), p.otp);
  const copy = node.querySelector('.copy');
  copy.addEventListener('click', () => copyCode(copy, p.otp));
  return {
    node,
    amount,
    expiresAt: 0, // fixé par render()
    scene: node.querySelector('.scene'),
    sun: node.querySelector('.sun'),
    left: node.querySelector('.left'),
  };
}

/** Deux groupes de trois chiffres, plus faciles à recopier ; lus chiffre par chiffre par un lecteur d'écran. */
function showCode(target, otp) {
  const spans = [otp.slice(0, 3), otp.slice(3)].map((part) => {
    const span = document.createElement('span');
    span.textContent = part;
    return span;
  });
  target.replaceChildren(...spans);
  target.setAttribute('role', 'img');
  target.setAttribute('aria-label', 'Code de confirmation : ' + otp.split('').join(' '));
}

function updateCard(card, now) {
  const seconds = Math.max(0, Math.ceil((card.expiresAt - now) / 1000));
  const ratio = Math.min(1, seconds / OTP_LIFETIME_S);
  card.scene.dataset.phase = seconds <= 60 ? 'dusk' : ratio <= 0.5 ? 'gold' : 'day';
  card.node.classList.toggle('soon', seconds <= 60);
  card.sun.setAttribute('cy', String(SUN_BOTTOM - (SUN_BOTTOM - SUN_TOP) * ratio));
  const minutes = Math.floor(seconds / 60);
  const rest = seconds % 60;
  card.left.textContent = minutes > 0
    ? `Expire dans ${minutes} min ${String(rest).padStart(2, '0')} s`
    : `Expire dans ${rest} s`;
}

async function copyCode(button, otp) {
  try {
    await navigator.clipboard.writeText(otp);
    button.textContent = 'Code copié';
  } catch (e) {
    button.textContent = 'Copie impossible';
  }
  clearTimeout(button.resetTimer);
  button.resetTimer = setTimeout(() => { button.textContent = 'Copier le code'; }, 2500);
}

function notice(text) {
  el('notice').textContent = text;
  el('notice').hidden = false;
}

// ---------- Recherche par référence ----------

async function lookup(event) {
  event.preventDefault();
  const mine = session;
  el('otp-error').textContent = '';
  el('lookup-result').hidden = true;
  const txId = el('txid').value.trim();
  if (!/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(txId)) {
    el('otp-error').textContent = 'Copiez la référence complète, tirets compris.';
    return;
  }
  busy('fetch-btn', 'Recherche…');
  try {
    const res = await fetch('/api/v1/cardholder/authorizations/' + encodeURIComponent(txId) + '/otp', {
      headers: { 'Authorization': 'Bearer ' + jwt },
      cache: 'no-store',
    });
    if (mine !== session) return;
    if (res.status === 401 || res.status === 403) {
      logout('Votre session a expiré, reconnectez-vous.');
      return;
    }
    if (res.status >= 500) {
      el('otp-error').textContent = 'La banque ne répond pas. Réessayez dans un instant.';
      return;
    }
    if (!res.ok) {
      // 404 volontairement non révélateur (absente, non éligible, expirée ou d'autrui)
      el('otp-error').textContent = 'Aucun code à afficher pour cette référence.';
      return;
    }
    const body = await res.json();
    if (mine !== session) return;
    el('lookup-result').textContent = body.otp;
    el('lookup-result').hidden = false;
  } catch (e) {
    if (mine === session) el('otp-error').textContent = 'Connexion impossible. Vérifiez votre réseau.';
  } finally {
    ready('fetch-btn');
  }
}

// ---------- Déconnexion et outils ----------

function logout(message = '') {
  jwt = null; // on efface le jeton en mémoire
  session += 1;
  pending = [];
  cards.clear();
  clearInterval(pollTimer);
  clearInterval(tickTimer);
  el('pending-list').replaceChildren();
  el('txid').value = '';
  el('lookup-result').textContent = '';
  el('lookup-result').hidden = true;
  el('otp-error').textContent = '';
  el('notice').hidden = true;
  el('announce').textContent = '';
  status('ok', 'Mise à jour automatique');
  document.title = 'Atlas Banque';
  el('otp-view').hidden = true;
  el('logout-btn').hidden = true;
  el('login-view').hidden = false;
  showGate('login');
  el('login-error').textContent = message;
}

function busy(id, label) {
  const button = el(id);
  button.dataset.label = button.textContent;
  button.textContent = label;
  button.disabled = true;
}

function ready(id) {
  const button = el(id);
  button.textContent = button.dataset.label;
  button.disabled = false;
}

el('login-form').addEventListener('submit', login);
el('change-form').addEventListener('submit', changePassword);
el('change-cancel').addEventListener('click', () => showGate('login'));
el('new-password').addEventListener('input', checkRules);
el('lookup-form').addEventListener('submit', lookup);
el('logout-btn').addEventListener('click', () => logout());
document.addEventListener('visibilitychange', () => { if (!document.hidden) refresh(); }); // retour depuis la boutique
document.querySelectorAll('.reveal').forEach((button) => button.addEventListener('click', () => {
  const input = el(button.dataset.for);
  const show = input.type === 'password';
  input.type = show ? 'text' : 'password';
  button.textContent = show ? 'Masquer' : 'Afficher';
  button.setAttribute('aria-pressed', String(show));
}));
