\set ON_ERROR_STOP on
DO $$
DECLARE a bigint; b bigint; vendor bigint; victim bigint;
BEGIN
 SELECT id INTO a FROM public.companies WHERE name='Company A';
 SELECT id INTO b FROM public.companies WHERE name='Company B';
 IF EXISTS (SELECT 1 FROM public.suppliers) THEN RAISE EXCEPTION 'No-scope access leaked'; END IF;
 PERFORM set_config('barstock.company_id',b::text,true);
 SELECT id INTO vendor FROM public.suppliers WHERE name='Same supplier';
 SELECT id INTO victim FROM public.products WHERE sku='SKU-A';
 IF vendor IS NULL OR victim IS NULL THEN RAISE EXCEPTION 'Fixture missing'; END IF;
 PERFORM set_config('barstock.company_id',a::text,true);
 IF EXISTS(SELECT 1 FROM public.products WHERE id=victim) THEN RAISE EXCEPTION 'Cross tenant read leaked'; END IF;
 BEGIN
   INSERT INTO public.suppliers(company_id,name) VALUES(b,'Spoof');
   RAISE EXCEPTION 'Cross-tenant insert allowed';
 EXCEPTION WHEN insufficient_privilege THEN NULL; END;
 BEGIN
   UPDATE public.products SET supplier_id=vendor WHERE sku='SKU-A';
   RAISE EXCEPTION 'Cross-tenant foreign key allowed';
 EXCEPTION WHEN foreign_key_violation THEN NULL; END;
 IF (SELECT count(*) FROM public.products WHERE sku='SKU-A')<>1 THEN RAISE EXCEPTION 'Same natural key per company failed'; END IF;
END $$;
