// RevenueCat REST API v1 (بالمفتاح السري REVENUECAT_SECRET_KEY، يبدأ بـ sk_).
// معرّف المستخدم في RevenueCat (app_user_id) = معرّف المستخدم في Supabase.

import type { SupabaseClient } from "jsr:@supabase/supabase-js@2";
import { PRODUCT, type Row } from "./subscriptions.ts";

const API = "https://api.revenuecat.com/v1";
const SECRET = Deno.env.get("REVENUECAT_SECRET_KEY") ?? "";
/** معرّف الاستحقاق في لوحة RevenueCat (Entitlements). */
export const ENTITLEMENT = Deno.env.get("REVENUECAT_ENTITLEMENT") ?? "premium";

/** RevenueCat مفعّل في الخادم؟ (وإلا تعمل الدوال بالتحقق المباشر من Google كما كانت). */
export const revenueCatEnabled = SECRET.length > 0;

/** صف RevenueCat في جدول subscriptions: مفتاحه "rc:<user id>" (ليس رمز شراء من Google). */
export const rcKey = (userId: string) => `rc:${userId}`;

type RcSubscription = {
  expires_date?: string | null;
  grace_period_expires_date?: string | null;
  period_type?: string;
  is_sandbox?: boolean;
  unsubscribe_detected_at?: string | null;
  billing_issues_detected_at?: string | null;
  refunded_at?: string | null;
  store?: string;
};

type RcEntitlement = {
  expires_date?: string | null;
  grace_period_expires_date?: string | null;
  product_identifier?: string;
};

async function rc(method: string, path: string): Promise<Response> {
  if (!SECRET) throw new Error("REVENUECAT_SECRET_KEY is not set");
  return await fetch(API + path, {
    method,
    headers: { Authorization: `Bearer ${SECRET}`, "Content-Type": "application/json" },
  });
}

/**
 * حالة الاستحقاق الآن من RevenueCat، بصيغة صف جدول subscriptions.
 * يعيد null إن لم يكن للمستخدم استحقاق «premium» أصلًا.
 */
export async function fetchEntitlement(userId: string): Promise<Row | null> {
  const r = await rc("GET", `/subscribers/${encodeURIComponent(userId)}`);
  if (!r.ok) throw new Error(`RevenueCat ${r.status}`);
  const sub = (await r.json()).subscriber ?? {};
  const ent: RcEntitlement | undefined = sub.entitlements?.[ENTITLEMENT];
  if (!ent) return null;

  const product = ent.product_identifier ?? PRODUCT;
  const s: RcSubscription = sub.subscriptions?.[product] ?? {};
  const now = Date.now();
  // نهاية الاستحقاق: تاريخ الانتهاء، أو نهاية فترة السماح عند تعثّر الدفع
  const ends = [ent.expires_date, ent.grace_period_expires_date, s.grace_period_expires_date]
    .filter((d): d is string => !!d).map((d) => Date.parse(d)).filter((t) => !Number.isNaN(t));
  const end = ends.length ? Math.max(...ends) : null;
  // expires_date = null: استحقاق دائم (ترقية يدوية من لوحة RevenueCat)؛ نعطيه سنة ويتجدد مع كل تحقق
  const expires = end ?? now + 365 * 24 * 60 * 60 * 1000;
  const refunded = s.refunded_at != null;
  const active = !refunded && expires > now;

  return {
    purchase_token: rcKey(userId),
    user_id: userId,
    product_id: product,
    state: refunded ? "REVOKED" : active ? (s.unsubscribe_detected_at ? "SUBSCRIPTION_STATE_CANCELED" : "SUBSCRIPTION_STATE_ACTIVE")
      : "SUBSCRIPTION_STATE_EXPIRED",
    expires_at: new Date(expires).toISOString(),
    auto_renewing: active && !s.unsubscribe_detected_at,
    in_trial: s.period_type === "trial",
    test_purchase: s.is_sandbox === true,
    linked_purchase_token: null,
    revoked: refunded,
  };
}

/** يسأل RevenueCat ويحدّث صف المستخدم في subscriptions (لدالة has_premium وسياسات RLS). */
export async function syncFromRevenueCat(db: SupabaseClient, userId: string): Promise<Row | null> {
  const row = await fetchEntitlement(userId);
  if (!row) {
    await db.from("subscriptions").update({ state: "SUBSCRIPTION_STATE_EXPIRED", auto_renewing: false, updated_at: new Date().toISOString() })
      .eq("purchase_token", rcKey(userId));
    return null;
  }
  const { error } = await db.from("subscriptions").upsert({ ...row, updated_at: new Date().toISOString() });
  if (error) throw error;
  return row;
}

/** حذف العميل من RevenueCat نهائيًا (عند حذف الحساب). 404 = محذوف من قبل. */
export async function deleteCustomer(userId: string): Promise<void> {
  const r = await rc("DELETE", `/subscribers/${encodeURIComponent(userId)}`);
  if (!r.ok && r.status !== 404) throw new Error(`RevenueCat delete ${r.status}`);
}
