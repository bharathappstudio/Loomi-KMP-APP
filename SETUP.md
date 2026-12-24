# Loomi Firebase setup

Do these steps once in the browser:

1. In Google Cloud Console, open the `echo-loomi-app` project. Make sure billing is enabled and enable Cloud Functions, Cloud Build, Artifact Registry, Cloud Run, Eventarc, Secret Manager, and Firebase Realtime Database APIs.
2. In **IAM & Admin → Service Accounts**, create a service account for GitHub Actions and create a JSON key. Under **IAM**, grant this account these project roles:
   - Cloud Functions Admin (`roles/cloudfunctions.admin`)
   - Cloud Run Admin (`roles/run.admin`)
   - Eventarc Admin (`roles/eventarc.admin`)
   - Cloud Build Editor (`roles/cloudbuild.builds.editor`)
   - Artifact Registry Administrator (`roles/artifactregistry.admin`)
   - Service Account User (`roles/iam.serviceAccountUser`)
   - Service Usage Consumer (`roles/serviceusage.serviceUsageConsumer`)
   - Secret Manager Viewer (`roles/secretmanager.viewer`)
3. In the repository on GitHub, open **Settings → Secrets and variables → Actions → New repository secret**. Name it `FIREBASE_SERVICE_ACCOUNT` and paste in the entire downloaded service-account JSON key. Do not commit the key.
4. In Google Cloud Console, open **Secret Manager** and create these three secrets with the matching LiveKit values: `LIVEKIT_URL`, `LIVEKIT_API_KEY`, and `LIVEKIT_API_SECRET`. Grant **Secret Manager Secret Accessor** (`roles/secretmanager.secretAccessor`) to the Cloud Functions runtime service account shown for the deployed functions. This is separate from the GitHub Actions service account.
5. In GitHub, open **Actions → Deploy Loomi Firebase functions → Run workflow**. The workflow reads the project ID from `app/google-services.json` and deploys only `notifyMessage` and `livekitToken`.

The Firebase project configuration contains a Firebase client API key in `app/google-services.json`. It is client-side project configuration, not a server credential; restrict its API usage in Google Cloud Console. No LiveKit credentials or service-account private keys belong in the repository.
