// إشعارات RevenueCat (Webhooks): تحدّث صف المستخدم في جدول subscriptions عند الشراء والتجديد
// والإلغاء والانتهاء والاسترداد ونقل الشراء بين الحسابات، فتبقى has_premium() صحيحة.
// (القسيمة في التطبيق لا تعتمد على هذا: دالة license تسأل RevenueCat مباشرة عند كل تحقق.)
//
// في لوحة RevenueCat ← Integrations ← Webhooks:
//   URL:                  https://<project>.supabase.co/functions/v1/revenuecat-webhook
//   Authorization header: نفس قيمة السر REVENUECAT_WEBHOOK_AUTH (سلسلة عشوائية طويلة)
// تُنشر بلا تحقق JWT (RevenueCat لا يرسل رمز Supabase)، والحماية بترويسة Authorization.

import { createClient } from "jsr:@supabase/supabase-js@2";
import { syncFromRevenueCat } from "../_shared/revenuecat.ts";

const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, {
  auth: { persistSession: false },
});

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function same(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let d = 0;
  for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return d === 0;
}

Deno.serve(async (req) => {
  const secret = Deno.env.get("REVENUECAT_WEBHOOK_AUTH") ?? "";
  const given = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  if (!secret || !same(given, secret)) return new Response("forbidden", { status: 403 });
  if (req.method !== "POST") return new Response("method", { status: 405 });

  let event: Record<string, any>;
  try {
    event = (await req.json()).event ?? {};
  } catch {
    return new Response("ignored", { status: 200 });
  }
  if (event.type === "TEST") return new Response("ok", { status: 200 });

  // كل معرّفات المستخدم في الحدث (الحالي، والأصلي، والأسماء البديلة، وطرفا النقل) التي هي حسابات Supabase
  const ids = new Set<string>(
    [event.app_user_id, event.original_app_user_id, ...(event.aliases ?? []), ...(event.transferred_from ?? []), ...(event.transferred_to ?? [])]
      .filter((x): x is string => typeof x === "string" && UUID.test(x)),
  );
  try {
    for (const id of ids) {
      // الحساب قد يكون حُذف: نتجاهله
      const { data } = await db.auth.admin.getUserById(id);
      if (!data?.user) continue;
      // أيًا كان نوع الحدث، نقرأ الحالة الحقيقية من RevenueCat
      await syncFromRevenueCat(db, id);
    }
  } catch (e) {
    console.error(e);
    // خطأ مؤقت: 500 فيعيد RevenueCat المحاولة لاحقًا
    return new Response("retry", { status: 500 });
  }
  return new Response("ok", { status: 200 });
});
