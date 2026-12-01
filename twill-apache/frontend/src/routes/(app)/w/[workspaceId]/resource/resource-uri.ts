export function readResourceUri(search: string): string | null {
  for (const parameter of search.slice(1).split('&')) {
    const uri = new URLSearchParams(`?${parameter}`).get('uri');
    if (uri === null) continue;

    // A literal HTTP(S) prefix means the query contains the URI directly.
    // Its escapes belong to the resource identifier and must reach the API intact.
    const rawValue = parameter.slice(parameter.indexOf('=') + 1);
    return /^https?:\/\//i.test(rawValue) ? rawValue : uri;
  }

  return null;
}
