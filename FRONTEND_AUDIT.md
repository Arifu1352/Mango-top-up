# Frontend Audit (আপনার পুরোনো ফাইল)

| Item | index.html | admin.html |
|---|---|---|
| Size | 283 KB | 182 KB |
| Firebase ব্যবহার | True | True |
| `apiKey` লাইন (HTML-এ) | 1 | 1 |
| Hard-coded admin email | [] | ['arifuzzaman@admin.app'] |
| Browser-এ সাপ্লায়ার API ফর্ম | False | True |
| External UID-checker API | ['https://auraffxserverinfocheckerapi.onrender.com/api/player?uid=UID_HERE'] | ['https://.../api/player?uid=UID_HERE'] |

## ঝুঁকি ও করণীয়
1. **সাপ্লায়ার API ব্রাউজারে (admin.html):** যে ফর্মে সাপ্লায়ার URL/Key বসানো হয়, তা ব্রাউজার/Firestore-এ থাকলে secret ফাঁস হতে পারে। → Phase 2-এ এটি `MANGO BD API MANAGER` (backend `/api/admin/suppliers`) দিয়ে বদলানো হবে।
2. **Firebase config HTML-এ:** Firebase Web `apiKey` প্রকাশ্য হওয়া স্বাভাবিক, কিন্তু **Firestore/Realtime DB Security Rules** কঠোর না হলে যে কেউ ডাটা পড়তে/লিখতে পারে। এখনই Firebase Console-এ Rules যাচাই করুন (wallet/order শুধু সার্ভার লিখবে)।
3. **Admin লগইন শুধু ক্লায়েন্ট-সাইড:** ব্যাকএন্ডের `/api/admin/login` (role-based) ব্যবহার করুন।
4. **Wallet/Order ক্লায়েন্ট থেকে লেখা:** ব্যবহারকারী নিজের ব্যালেন্স বদলাতে পারে — Phase 2-এ সব ব্যালেন্স/অর্ডার ব্যাকএন্ডে যাবে (এখন API প্রস্তুত)।
5. **UID checker:** তৃতীয় পক্ষের URL সরাসরি ব্রাউজার থেকে। বিশ্বস্ততা/uptime নিয়ন্ত্রণে নেই; ব্যাকএন্ডের `uid_validate` কনফিগে আনা যাবে।

## Phase 2 পরিকল্পনা
Firebase Auth/Firestore → Backend API মাইগ্রেশন, Admin UI-তে Supplier/Config Editor, Product Sync, Reports UI, Polling worker (Redis), OpenAPI import।
