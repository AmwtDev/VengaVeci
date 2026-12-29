import { useCallback, useEffect, useRef, useState } from 'react';
/**
 * Loads data for a view and keeps the last good value while it reloads, so a
 * page shows skeletons only on its first load.
 */
export function useAsync(loader, deps) {
    const [state, setState] = useState({ status: 'loading', data: undefined, error: undefined });
    const [version, setVersion] = useState(0);
    const loaderRef = useRef(loader);
    loaderRef.current = loader;
    useEffect(() => {
        const controller = new AbortController();
        setState((previous) => ({ status: 'loading', data: previous.data, error: undefined }));
        loaderRef.current(controller.signal)
            .then((data) => { if (!controller.signal.aborted)
            setState({ status: 'ready', data, error: undefined }); })
            .catch((error) => {
            if (!controller.signal.aborted)
                setState((previous) => ({ status: 'error', data: previous.data, error }));
        });
        return () => controller.abort();
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [version, ...deps]);
    const reload = useCallback(() => setVersion((value) => value + 1), []);
    return { ...state, reload, firstLoad: state.status === 'loading' && state.data === undefined };
}
