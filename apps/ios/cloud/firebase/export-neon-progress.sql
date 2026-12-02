\set ON_ERROR_STOP on
BEGIN READ ONLY;
SET LOCAL ROLE qiraat_sync_runtime;
SELECT set_config('qiraat.account_id', :'account_id', true) AS qiraat_export_scope \gset
SELECT row_to_json(progress)
FROM (
    SELECT account_id, dataset, revision, snapshot
    FROM public.qiraat_progress
    WHERE account_id = :'account_id'
      AND dataset IN ('khatma', 'memorization')
    ORDER BY dataset
) AS progress;
COMMIT;
