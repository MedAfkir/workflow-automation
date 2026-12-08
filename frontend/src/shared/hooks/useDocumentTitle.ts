import { useEffect } from 'react';

export function useDocumentTitle(pageTitle: string) {
  const title = `${pageTitle} \u00b7 wf`;

  useEffect(() => {
    const previous = document.title;
    document.title = title;
    return () => {
      document.title = previous;
    };
  }, [title]);
}
