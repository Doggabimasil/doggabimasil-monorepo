import { initializeApp } from 'https://www.gstatic.com/firebasejs/13.2.0/firebase-app.js';
import { getAuth, inMemoryPersistence, setPersistence, signInWithEmailAndPassword, signInWithPopup, GoogleAuthProvider, signOut } from 'https://www.gstatic.com/firebasejs/13.2.0/firebase-auth.js';
const $ = id => document.getElementById(id);
let auth, verifiedUid, busy = false, accepted = false;
function render() { $('remove').disabled = busy || accepted || !verifiedUid || !$('confirm').checked; $('emailLogin').disabled = busy || accepted; $('googleLogin').disabled = busy || accepted; }
async function verify(action) {
 if (busy || accepted) return;
 busy = true; verifiedUid = null; render();
 try { const result = await action(); verifiedUid = result.user.uid; $('account').textContent = result.user.email || '본인 확인됨'; $('status').textContent = '본인 확인을 마쳤어요. 회원탈퇴를 눌러 진행해 주세요.'; }
 catch { $('status').textContent = '본인 확인에 실패했거나 취소했습니다. 앱에서 사용한 계정으로 다시 시도해 주세요.'; }
 finally { $('password').value = ''; busy = false; render(); }
}
try {
 const response = await fetch('/account-deletion/config', {cache:'no-store'});
 if (!response.ok) throw new Error();
 auth = getAuth(initializeApp(await response.json())); await setPersistence(auth, inMemoryPersistence);
 $('emailForm').onsubmit = event => { event.preventDefault(); const password = $('password').value; verify(() => signInWithEmailAndPassword(auth, $('email').value, password)); };
 $('googleLogin').onclick = () => verify(() => signInWithPopup(auth, new GoogleAuthProvider()));
 $('confirm').onchange = render;
 $('remove').onclick = async () => {
  if ($('remove').disabled) return;
  busy = true; render();
  try {
   const user = auth.currentUser;
   if (!user || user.uid !== verifiedUid) throw new Error();
   const response = await fetch('/api/v1/members/me/deletion-requests', {method:'POST', headers:{Authorization:'Bearer '+await user.getIdToken(true)}});
   const result = await response.json();
   if (response.status !== 202 || result.status !== 'accepted') throw new Error();
   accepted = true;
   $('status').textContent = '회원탈퇴가 접수됐어요. 7일 안에 같은 계정으로 앱에 다시 로그인하고 확인하면 탈퇴를 취소할 수 있어요. 7일이 지나면 계정과 개인 기록을 복구할 수 없어요.';
   verifiedUid = null; await signOut(auth);
  } catch { $('status').textContent = '접수를 확인하지 못했습니다. 본인 확인 후 다시 시도해 주세요. 같은 요청을 재시도해도 중복 접수되지 않습니다.'; }
  finally { busy = false; render(); }
 };
} catch { $('status').textContent = '현재 웹 본인 확인을 준비 중입니다. 앱의 계정 설정에서 회원탈퇴를 진행해 주세요.'; $('emailLogin').disabled = true; $('googleLogin').disabled = true; }
