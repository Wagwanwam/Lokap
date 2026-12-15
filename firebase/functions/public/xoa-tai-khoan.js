// Trang xoá tài khoản Lokap (/xoa-tai-khoan). Đăng nhập bằng Firebase Auth (SDK web bản modular, ghim
// phiên bản), xác nhận, rồi gọi /api/delete-account với ID token mới. Phiên chỉ lưu trong tab này.
import { initializeApp } from 'https://www.gstatic.com/firebasejs/13.5.0/firebase-app.js';
import {
  GoogleAuthProvider, browserPopupRedirectResolver, browserSessionPersistence, initializeAuth,
  onAuthStateChanged, signInWithEmailAndPassword, signInWithPopup, signOut
} from 'https://www.gstatic.com/firebasejs/13.5.0/firebase-auth.js';

const FIRESTORE_LITE_URL = 'https://www.gstatic.com/firebasejs/13.5.0/firebase-firestore-lite.js';
const configPromise = fetch('/api/web-config');

const $ = (id) => document.getElementById(id);
const STEPS = ['step-signin', 'step-confirm', 'step-done'];

let app = null;
let auth = null;
let firestorePromise = null;
const loadFirestore = () => (firestorePromise ??= import(FIRESTORE_LITE_URL).catch((err) => {
  firestorePromise = null;
  throw err;
}));
let username = null;
let deleting = false;
let finished = false;

function show(step, focus) {
  for (const id of STEPS) $(id).hidden = id !== step;
  if (focus) $(step).querySelector('h2').focus();
}

const setStatus = (text) => { $('status').textContent = text; };

function setError(text) {
  $('error').textContent = text ?? '';
  $('error').hidden = !text;
}

function setBusy(busy) {
  for (const control of document.querySelectorAll('main input, main button')) control.disabled = busy;
}

// "XÓA", "xoá", "@alice" đều được chấp nhận.
const plain = (text) => text.normalize('NFD').replace(/\p{Mn}/gu, '').replace(/[đĐ]/g, 'd').trim();

function phraseMatches() {
  const typed = plain($('phrase').value);
  if (typed.toUpperCase() === 'XOA') return true;
  return Boolean(username) && typed.replace(/^@/, '').toLowerCase() === username.toLowerCase();
}

function signInMessage(error) {
  switch (error?.code) {
    case 'auth/invalid-credential':
    case 'auth/invalid-login-credentials':
    case 'auth/wrong-password':
    case 'auth/user-not-found':
    case 'auth/invalid-email':
      return 'Email hoặc mật khẩu không đúng.';
    case 'auth/too-many-requests':
      return 'Thử sai quá nhiều lần. Đợi vài phút rồi thử lại.';
    case 'auth/user-disabled':
      return 'Tài khoản này đã bị khoá.';
    case 'auth/network-request-failed':
      return 'Mất kết nối mạng. Kiểm tra mạng rồi thử lại.';
    case 'auth/popup-blocked':
      return 'Trình duyệt đã chặn cửa sổ đăng nhập Google. Cho phép cửa sổ bật lên rồi thử lại.';
    case 'auth/unauthorized-domain':
      return 'Trang này chưa được phép đăng nhập Google. Hãy báo nhóm Lokap.';
    case 'auth/account-exists-with-different-credential':
      return 'Email này đăng nhập bằng cách khác. Hãy dùng email và mật khẩu.';
    case 'auth/popup-closed-by-user':
    case 'auth/cancelled-popup-request':
      return null;
    default:
      return 'Không đăng nhập được. Thử lại sau.';
  }
}

function showSignIn(focus) {
  username = null;
  setStatus('Đăng nhập bằng tài khoản Lokap muốn xoá.');
  show('step-signin', focus);
}

async function showConfirm(user, focus) {
  $('who').textContent = user.email || user.displayName || 'Tài khoản Lokap';
  $('understand').checked = false;
  $('phrase').value = '';
  $('phrase-label').textContent = 'Nhập XOA để xác nhận';
  username = null;
  setStatus('Đã đăng nhập. Đọc kỹ danh sách ở trên rồi xác nhận.');
  show('step-confirm', focus);
  try {
    const { doc, getDoc, getFirestore } = await loadFirestore();
    const profile = await getDoc(doc(getFirestore(app), 'users', user.uid));
    const name = profile.exists() ? profile.get('username') : null;
    if (typeof name === 'string' && name && auth.currentUser?.uid === user.uid) {
      username = name;
      $('phrase-label').textContent = `Nhập tên người dùng ${name} hoặc XOA để xác nhận`;
      $('who').textContent = `${name} (${user.email || 'Google'})`;
    }
  } catch {
    // Không đọc được hồ sơ (chưa tạo, mất mạng): vẫn xác nhận bằng XOA.
  }
}

function showDone(result) {
  const lines = [
    `Đã xoá ${result.posts ?? 0} ảnh đã gửi, ${result.comments ?? 0} bình luận, ${result.messages ?? 0} tin nhắn.`,
    'Bạn đã được đăng xuất.'
  ];
  if (result.cloudinary === 'failed' || result.cloudinary === 'skipped_not_configured') {
    lines.unshift('Tài khoản đã xoá, nhưng file ảnh trên máy chủ ảnh chưa xoá được. Hãy báo nhóm Lokap để xoá giúp.');
  }
  $('done-detail').textContent = lines.join(' ');
  setStatus('');
  show('step-done', true);
}

async function deleteAccount() {
  const user = auth.currentUser;
  if (!user) return showSignIn(true);
  deleting = true;
  setError('');
  setBusy(true);
  setStatus('Đang xoá… có thể mất đến 1 phút. Đừng đóng trang.');
  let status = 0;
  let body = null;
  try {
    // Token mới; auth_time vẫn là lúc đăng nhập nên máy chủ biết đăng nhập đã bao lâu.
    const token = await user.getIdToken(true);
    const response = await fetch('/api/delete-account', { method: 'POST', headers: { Authorization: `Bearer ${token}` } });
    status = response.status;
    body = await response.json().catch(() => null);
  } catch {
    status = 0;
  }
  deleting = false;
  if (status === 200 && body?.ok === true) {
    finished = true;
    showDone(body);
    await signOut(auth).catch(() => {});
    return;
  }
  setBusy(false);
  if (status === 401) {
    setError(body?.error === 'requires_recent_login'
      ? 'Bạn đã đăng nhập hơn 10 phút. Vì an toàn, hãy đăng nhập lại rồi xác nhận lần nữa.'
      : 'Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.');
    await signOut(auth).catch(() => {});
    showSignIn(true);
    return;
  }
  setStatus('');
  if (status === 409) {
    setError('Bạn vẫn là chủ album Chuyến đi. Mở ứng dụng Lokap để chuyển quyền chủ hoặc đóng album, rồi quay lại xoá tài khoản.');
    return;
  }
  setError(status === 429
    ? 'Bạn đã thử quá nhiều lần. Đợi 1 phút rồi bấm Xoá tài khoản lần nữa.'
    : 'Chưa xoá xong (mạng chậm hoặc máy chủ bận). Bấm Xoá tài khoản lần nữa để xoá tiếp phần còn lại.');
}

function wireEvents() {
  $('signin-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const email = $('email').value.trim();
    const password = $('password').value;
    $('email').setAttribute('aria-invalid', String(!email));
    $('password').setAttribute('aria-invalid', String(!password));
    if (!email || !password) {
      setError('Nhập email và mật khẩu.');
      (email ? $('password') : $('email')).focus();
      return;
    }
    setError('');
    setBusy(true);
    try {
      await signInWithEmailAndPassword(auth, email, password);
      $('password').value = '';
    } catch (error) {
      setError(signInMessage(error));
    } finally {
      setBusy(false);
    }
  });

  $('google').addEventListener('click', () => {
    setError('');
    setBusy(true);
    // Gọi ngay trong sự kiện bấm, không await trước đó, để trình duyệt không chặn cửa sổ bật lên.
    signInWithPopup(auth, new GoogleAuthProvider())
      .catch((error) => setError(signInMessage(error)))
      .finally(() => setBusy(false));
  });

  $('confirm-form').addEventListener('submit', (event) => {
    event.preventDefault();
    if (deleting) return;
    const understood = $('understand').checked;
    const typed = phraseMatches();
    $('phrase').setAttribute('aria-invalid', String(!typed));
    if (!understood) {
      setError('Đánh dấu ô "Tôi hiểu…" để tiếp tục.');
      $('understand').focus();
      return;
    }
    if (!typed) {
      setError(username ? `Nhập đúng ${username} hoặc XOA.` : 'Nhập đúng XOA.');
      $('phrase').focus();
      return;
    }
    deleteAccount();
  });

  $('signout').addEventListener('click', () => {
    setError('');
    signOut(auth).catch(() => {});
  });
}

async function start() {
  let config;
  try {
    const response = await configPromise;
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    config = await response.json();
  } catch {
    setStatus('');
    setError('Trang xoá tài khoản chưa sẵn sàng (chưa cấu hình hoặc mất mạng). Tải lại trang hoặc báo nhóm Lokap.');
    return;
  }
  app = initializeApp(config);
  auth = initializeAuth(app, { persistence: browserSessionPersistence, popupRedirectResolver: browserPopupRedirectResolver });
  auth.languageCode = 'vi';
  wireEvents();
  let first = true;
  onAuthStateChanged(auth, (user) => {
    const focus = !first;
    first = false;
    if (finished || deleting) return;
    if (user) showConfirm(user, focus);
    else if ($('step-signin').hidden) showSignIn(focus);
  });
}

start();
