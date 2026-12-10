-- مفتاح تشغيل الاشتراك عن بُعد، وهدية المستخدمين الأوائل.
--
-- التطبيق (نسخة الإطلاق المجاني) يقرأ الصف subscriptions عند كل فتح:
--   enabled = false ← كل المزايا مجانية، بلا شاشة اشتراك.
--   enabled = true  ← الاشتراك يعمل (الأقفال وشاشة الاشتراك)، دون تحديث التطبيق.
-- since: وقت أول تشغيل، يُكتب تلقائيًا. أول 1000 حساب أُنشئت قبله تحصل على Premium مجانًا للأبد (انظر 20261210180000_founders_limit.sql).
--
-- التشغيل:  update public.app_config set value = value || '{"enabled": true}'  where key = 'subscriptions';
-- الإيقاف:  update public.app_config set value = value || '{"enabled": false}' where key = 'subscriptions';
-- (الإيقاف لا يمسح since، فيبقى الأوائل هم أنفسهم إن أُعيد التشغيل.)

create table if not exists public.app_config (
  key text primary key,
  value jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);

alter table public.app_config enable row level security;
-- قراءة فقط للجميع (لا أسرار فيه)؛ الكتابة من لوحة Supabase أو بمفتاح الخدمة فقط
drop policy if exists "app_config: public read" on public.app_config;
create policy "app_config: public read" on public.app_config for select to anon, authenticated using (true);

create or replace function public.app_config_stamp() returns trigger
language plpgsql as $$
begin
  new.updated_at := now();
  if new.key = 'subscriptions'
     and coalesce((new.value ->> 'enabled')::boolean, false)
     and new.value ->> 'since' is null then
    new.value := new.value || jsonb_build_object('since', to_char(now() at time zone 'utc', 'YYYY-MM-DD"T"HH24:MI:SS"Z"'));
  end if;
  return new;
end $$;

drop trigger if exists app_config_stamp on public.app_config;
create trigger app_config_stamp before insert or update on public.app_config
  for each row execute function public.app_config_stamp();

insert into public.app_config (key, value) values ('subscriptions', '{"enabled": false}')
  on conflict (key) do nothing;
