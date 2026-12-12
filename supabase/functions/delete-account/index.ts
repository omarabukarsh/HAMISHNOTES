// حذف الحساب من داخل التطبيق (شرط Google Play و Apple).
//
// الطلب: POST مع رمز دخول المستخدم في Authorization.
// 1. يلغي تجديد كل اشتراك فعّال للمستخدم في Google Play، فلا يُخصم منه مال على حساب محذوف.
//    (RevenueCat لا يملك أمر إلغاء لاشتراكات Google Play، فنلغي مباشرة برموز الشراء المحفوظة.)
//    إن تعذّر الإلغاء لا يُحذف شيء ويُرد cancel_failed، ليلغيه المستخدم من Play ثم يعيد المحاولة.
// 2. يحذف العميل من RevenueCat (إن كان مفعّلًا).
// 3. يحذف المستخدم من Supabase Auth؛ صفوف subscriptions و integrity_failures تُحذف معه (on delete cascade).

import { createClient } from "jsr:@supabase/supabase-js@2";
import { cancelSubscription } from "../_shared/google.ts";
import { deleteCustomer, revenueCatEnabled } from "../_shared/revenuecat.ts";
import { entitled, PKG, syncFromGoogle } from "../_shared/subscriptions.ts";

const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, {
  auth: { persistSession: false },
});

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "method" }, 405);

  const jwt = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  const { data: auth } = await db.auth.getUser(jwt);
  const user = auth?.user;
  if (!user) return json({ error: "auth" }, 401);

  const { data: subs, error } = await db.from("subscriptions")
    .select("purchase_token, product_id, state, expires_at, auto_renewing, revoked")
    .eq("user_id", user.id);
  if (error) {
    console.error(error);
    return json({ error: "server" }, 500);
  }

  // صفوف "rc:" ملخص من RevenueCat وليست رموز Google
  const candidates = (subs ?? []).filter((s) =>
    !s.purchase_token.startsWith("rc:") && !s.revoked && s.expires_at != null && Date.parse(s.expires_at) > Date.now()
  );
  let cancelled = 0;
  try {
    for (const s of candidates) {
      // مع RevenueCat لا تصل إشعارات Google إلى جدولنا، فنقرأ الحالة الحقيقية قبل الإلغاء
      const fresh = revenueCatEnabled ? await syncFromGoogle(db, s.purchase_token, user.id, { skipOwnerCheck: true }) : s;
      if (!fresh || !fresh.auto_renewing || !entitled({ state: fresh.state ?? "SUBSCRIPTION_STATE_ACTIVE", expires_at: fresh.expires_at, revoked: fresh.revoked })) continue;
      await cancelSubscription(PKG, fresh.product_id, s.purchase_token);
      cancelled++;
    }
  } catch (e) {
    console.error(e);
    return json({ error: "cancel_failed" }, 502);
  }

  if (revenueCatEnabled) {
    try {
      await deleteCustomer(user.id);
    } catch (e) {
      console.error(e);
      return json({ error: "server" }, 500);
    }
  }

  const { error: delError } = await db.auth.admin.deleteUser(user.id);
  if (delError) {
    console.error(delError);
    return json({ error: "server" }, 500);
  }
  return json({ ok: true, cancelled });
});
