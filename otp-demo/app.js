// Application porteur de démonstration (CFL-48).
// Servie par le Nginx de la VM sous /porteur/ (même origine que /api/), ou en local via serve.py.
// Le JWT reste uniquement en mémoire, jamais dans localStorage/sessionStorage, et il est effacé à la
// déconnexion. Les codes ne sont jamais journalisés.

const POLL_MS = 3000;

let jwt = null;
let pollTimer = null;
let tickTimer = null;
let pending = [];

const el = (id) => document.getElementById(id);
const money = new Intl.NumberFormat('fr-MA', { style: 'currency', currency: 'MAD' });

async function login(event) {
  event.preventDefault();
  el('login-error').textContent = '';
  const phoneNumber = el('phone').value.replace(/\s/g, '');
  const password = el('password').value;
  if (!phoneNumber || !password) {
    el('login-error').textContent = 'Saisissez votre téléphone et votre mot de passe.';
    return;
  }
  try {
    const res = await fetch('/api/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ phoneNumber, password }),
    });
    if (res.status === 429) {
      el('login-error').textContent = 'Trop de tentatives. Réessayez dans une minute.';
      return;
    }
    if (!res.ok) {
      el('login-error').textContent = 'Téléphone ou mot de passe incorrect.';
      return;
    }
    const body = await res.json();
    if (body.passwordChangeRequired) {
      el('login-error').textContent = 'Mot de passe provisoire : changez-le avant d’utiliser l’application.';
      return;
    }
    jwt = body.token; // conservé en mémoire uniquement
    el('password').value = '';
    el('login-view').classList.add('hidden');
    el('otp-view').classList.remove('hidden');
    el('logout-btn').classList.remove('hidden');
    startPolling();
  } catch (e) {
    el('login-error').textContent = 'Connexion impossible. Vérifiez votre réseau.';
  }
}

function startPolling() {
  refresh();
  pollTimer = setInterval(() => { if (!document.hidden) refresh(); }, POLL_MS);
  tickTimer = setInterval(render, 1000);
}

async function refresh() {
  if (!jwt) return;
  try {
    const res = await fetch('/api/v1/cardholder/authorizations/pending-otp', {
      headers: { 'Authorization': 'Bearer ' + jwt },
      cache: 'no-store',
    });
    if (res.status === 401 || res.status === 403) {
      logout('Session expirée, reconnectez-vous.');
      return;
    }
    if (!res.ok) {
      el('poll-error').textContent = 'La banque ne répond pas, nouvel essai…';
      return;
    }
    el('poll-error').textContent = '';
    pending = await res.json();
    render();
  } catch (e) {
    el('poll-error').textContent = 'Connexion perdue, nouvel essai…';
  }
}

function render() {
  const now = Date.now();
  const live = pending.filter((p) => new Date(p.otpExpiresAt).getTime() > now);
  const list = el('pending-list');
  list.replaceChildren(...live.map((p) => item(p, now)));
  el('empty').classList.toggle('hidden', live.length > 0);
}

function item(p, now) {
  const node = el('pending-item').content.firstElementChild.cloneNode(true);
  const expires = new Date(p.otpExpiresAt).getTime();
  const secondsLeft = Math.max(0, Math.round((expires - now) / 1000));
  node.querySelector('.amount').textContent = money.format(p.amountCents / 100);
  node.querySelector('.card').textContent = 'Carte ' + p.maskedPan;
  node.querySelector('.code').textContent = p.otp;
  node.querySelector('.expires').textContent =
    'Expire dans ' + Math.floor(secondsLeft / 60) + ' min ' + String(secondsLeft % 60).padStart(2, '0') + ' s';
  node.querySelector('.timer span').style.width = Math.min(100, (secondsLeft / 300) * 100) + '%';
  const copy = node.querySelector('.copy');
  copy.addEventListener('click', async () => {
    try {
      await navigator.clipboard.writeText(p.otp);
      copy.textContent = 'Code copié';
    } catch (e) {
      copy.textContent = 'Copie impossible';
    }
  });
  return node;
}

async function lookup(event) {
  event.preventDefault();
  el('otp-error').textContent = '';
  el('lookup-result').classList.add('hidden');
  const txId = el('txid').value.trim();
  if (!txId) {
    el('otp-error').textContent = 'Saisissez la référence du paiement.';
    return;
  }
  try {
    const res = await fetch('/api/v1/cardholder/authorizations/' + encodeURIComponent(txId) + '/otp', {
      headers: { 'Authorization': 'Bearer ' + jwt },
      cache: 'no-store',
    });
    if (res.status === 401 || res.status === 403) {
      logout('Session expirée, reconnectez-vous.');
      return;
    }
    if (!res.ok) {
      // 404 volontairement non révélateur (absente, non éligible, expirée ou d'autrui)
      el('otp-error').textContent = 'Aucun code à afficher pour cette référence.';
      return;
    }
    const body = await res.json();
    el('lookup-result').textContent = body.otp;
    el('lookup-result').classList.remove('hidden');
  } catch (e) {
    el('otp-error').textContent = 'Connexion impossible. Vérifiez votre réseau.';
  }
}

function logout(message) {
  jwt = null; // on efface le jeton en mémoire
  pending = [];
  clearInterval(pollTimer);
  clearInterval(tickTimer);
  el('pending-list').replaceChildren();
  el('txid').value = '';
  el('lookup-result').textContent = '';
  el('lookup-result').classList.add('hidden');
  el('otp-error').textContent = '';
  el('poll-error').textContent = '';
  el('otp-view').classList.add('hidden');
  el('logout-btn').classList.add('hidden');
  el('login-view').classList.remove('hidden');
  el('login-error').textContent = typeof message === 'string' ? message : '';
}

el('login-form').addEventListener('submit', login);
el('lookup-form').addEventListener('submit', lookup);
el('logout-btn').addEventListener('click', () => logout());
