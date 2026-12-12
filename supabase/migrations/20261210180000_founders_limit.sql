-- هدية المستخدمين الأوائل: لأول 1000 حساب فقط (بترتيب تاريخ إنشاء الحساب، قبل أول تشغيل للاشتراك).
--
-- عند أول تشغيل للاشتراك (حين يُكتب since) تُحفظ قائمة الأوائل مرة واحدة في جدول founders،
-- فلا تتغير بعدها حتى لو حُذفت حسابات أو أُوقف الاشتراك وأُعيد تشغيله.
-- العدد من app_config: founders_limit (الافتراضي 1000). لتغييره قبل التشغيل:
--   update public.app_config set value = value || '{"founders_limit": 500}' where key = 'subscriptions';
-- إرجاع كل شيء كما كان قبل الإطلاق (يمسح since وقائمة الأوائل):
--   update public.app_config set value = '{"enabled": false}' where key = 'subscriptions';

create table if not exists public.founders (
  user_id uuid primary key references auth.users (id) on delete cascade,
  rank int not null,
  created_at timestamptz not null default now()
);
-- لا سياسات: لا يقرؤه إلا مفتاح الخدمة (دالة license)
alter table public.founders enable row level security;

create or replace function public.app_config_stamp() returns trigger
language plpgsql security definer set search_path = public, auth as $$
declare
  lim int;
begin
  new.updated_at := now();
  if new.key = 'subscriptions' then
    if coalesce((new.value ->> 'enabled')::boolean, false) and new.value ->> 'since' is null then
      new.value := new.value || jsonb_build_object('since', to_char(now() at time zone 'utc', 'YYYY-MM-DD"T"HH24:MI:SS"Z"'));
    end if;
    if new.value ->> 'since' is null then
      delete from public.founders where true;
    elsif tg_op = 'INSERT' or old.value ->> 'since' is distinct from new.value ->> 'since' then
      lim := coalesce((new.value ->> 'founders_limit')::int, 1000);
      delete from public.founders where true;
      insert into public.founders (user_id, rank)
        select id, row_number() over (order by created_at, id)
        from auth.users
        where created_at < (new.value ->> 'since')::timestamptz
        order by created_at, id
        limit lim;
    end if;
  end if;
  return new;
end $$;

-- إن كان الاشتراك قد شُغّل قبل هذا التعديل: احفظ القائمة الآن لنفس since
insert into public.founders (user_id, rank)
  select u.id, row_number() over (order by u.created_at, u.id)
  from auth.users u, public.app_config c
  where c.key = 'subscriptions' and c.value ->> 'since' is not null
    and u.created_at < (c.value ->> 'since')::timestamptz
  order by u.created_at, u.id
  limit (select coalesce((value ->> 'founders_limit')::int, 1000) from public.app_config where key = 'subscriptions')
on conflict (user_id) do nothing;
