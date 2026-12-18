// Démo porteur OTP (CFL-48). Appels relayés par le proxy local (serve.py) vers la Gateway,
// donc en même origine : URLs relatives. Le JWT reste uniquement en mémoire (variable ci-dessous),
// jamais dans localStorage/sessionStorage, et il est effacé à la déconnexion.

let jwt = null;

const el = (id) => document.getElementById(id);

async function login() {
  el('login-error').textContent = '';
  const phoneNumber = el('phone').value.trim();
  const password = el('password').value;
  try {
    const res = await fetch('/api/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ phoneNumber, password }),
    });
    if (!res.ok) {
      el('login-error').textContent = 'Connexion refusée (' + res.status + ').';
      return;
    }
    const body = await res.json();
    jwt = body.token; // conservé en mémoire uniquement
    el('login-view').classList.add('hidden');
    el('otp-view').classList.remove('hidden');
  } catch (e) {
    el('login-error').textContent = 'Erreur réseau.';
  }
}

async function fetchOtp() {
  el('otp-error').textContent = '';
  el('otp-result').classList.add('hidden');
  const txId = el('txid').value.trim();
  if (!txId) {
    el('otp-error').textContent = 'Saisir la référence du paiement.';
    return;
  }
  try {
    const res = await fetch('/api/v1/cardholder/authorizations/' + encodeURIComponent(txId) + '/otp', {
      headers: { 'Authorization': 'Bearer ' + jwt },
    });
    if (res.status === 401 || res.status === 403) {
      el('otp-error').textContent = 'Session expirée, reconnectez-vous.';
      logout();
      return;
    }
    if (!res.ok) {
      // 404 volontairement non révélateur (transaction absente, non éligible, expirée ou d'autrui)
      el('otp-error').textContent = 'Aucun code à afficher pour cette référence.';
      return;
    }
    const body = await res.json();
    el('otp-value').textContent = body.otp;
    el('otp-expiry').textContent = new Date(body.otpExpiresAt).toLocaleString();
    el('otp-result').classList.remove('hidden');
  } catch (e) {
    el('otp-error').textContent = 'Erreur réseau.';
  }
}

function logout() {
  jwt = null; // on efface le jeton en mémoire
  el('txid').value = '';
  el('otp-value').textContent = '';
  el('otp-expiry').textContent = '';
  el('otp-result').classList.add('hidden');
  el('otp-error').textContent = '';
  el('otp-view').classList.add('hidden');
  el('login-view').classList.remove('hidden');
}

el('login-btn').addEventListener('click', login);
el('fetch-btn').addEventListener('click', fetchOtp);
el('logout-btn').addEventListener('click', logout);
