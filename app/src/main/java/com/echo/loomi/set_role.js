// Run on your computer, never inside the app:
//   npm install firebase-admin
//   GOOGLE_APPLICATION_CREDENTIALS=serviceAccountKey.json node set_role.js
const { initializeApp, applicationDefault } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');

initializeApp({ credential: applicationDefault() });

(async () => {
  let pageToken;
  do {
    const page = await getAuth().listUsers(1000, pageToken);
    for (const user of page.users) {
      await getAuth().setCustomUserClaims(user.uid, {
        ...user.customClaims,
        role: 'authenticated',
      });
      console.log('done', user.uid);
    }
    pageToken = page.pageToken;
  } while (pageToken);
})();
