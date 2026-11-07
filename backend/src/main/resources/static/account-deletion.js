import { initializeApp } from 'https://www.gstatic.com/firebasejs/13.2.0/firebase-app.js';
import { getAuth, inMemoryPersistence, setPersistence, signInWithEmailAndPassword, signInWithPopup, GoogleAuthProvider, signOut } from 'https://www.gstatic.com/firebasejs/13.2.0/firebase-auth.js';
const $ = id => document.getElementById(id);
let auth, verifiedUid, busy = false, accepted = false;
function render() { $('remove').disabled = busy || accepted || !verifiedUid || !$('confirm').checked; $('emailLogin').disabled = busy || accepted; $('googleLogin').disabled = busy || accepted; }
async function verify(action) {
 if (busy || accepted) return;
 busy = true; verifiedUid = null; render();
 try { const result = await action(); verifiedUid = result.user.uid; $('account').textContent = result.user.email || '본인 확인됨'; $('status').textContent = '본인 확인을 마쳤습니다. 삭제 요청 버튼을 눌러 접수해 주세요.'; }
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
   $('status').textContent = '삭제 요청이 접수됐습니다. 현재 계정 이용은 차단됐으며 실제 삭제 완료와는 다릅니다. 개인 데이터 삭제 기한: '+result.activeDeletionDueAt+' / 백업 만료 기한: '+result.backupExpiryDueAt;
   verifiedUid = null; await signOut(auth);
  } catch { $('status').textContent = '접수를 확인하지 못했습니다. 본인 확인 후 다시 시도해 주세요. 같은 요청을 재시도해도 중복 접수되지 않습니다.'; }
  finally { busy = false; render(); }
 };
} catch { $('status').textContent = '현재 웹 본인 확인을 준비 중입니다. 앱의 계정 설정에서 삭제를 요청해 주세요.'; $('emailLogin').disabled = true; $('googleLogin').disabled = true; }
