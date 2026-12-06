const { chromium } = require('playwright');
const assert = require('node:assert/strict');

(async () => {
  const browser = await chromium.launch({ headless: true });
  try {
    const page = await browser.newPage();
    const one = 'a'.repeat(40), two = 'b'.repeat(40), pending = 'c'.repeat(40);
    const manifests = new Map([[one, ['Painel antigo', 'src/Old.kt']], [two, ['Painel novo', 'src/New.kt']]]);
    const json = (route, data) => route.fulfill({ json: data });
    await page.route('**/index.json', (route) => json(route, [
      { sha: one, subject: 'Primeiro' }, { sha: two, subject: 'Segundo' }
    ]));
    await page.route('**/commits/*/manifest.json', (route) => {
      const sha = new URL(route.request().url()).pathname.split('/').at(-2);
      if (!manifests.has(sha)) return route.fulfill({ status: 404 });
      const [subject, source] = manifests.get(sha);
      return json(route, {
        sha, subject, files: [source, 'README.md'],
        inventory: { screens: [{ id: 'home', title: subject, flow: 'Abrir', sources: [source], scenarios: [{ id: 'success' }] }] },
        captures: [{ screen: 'home', scenario: 'success', image: 'png/home/success.png' }]
      });
    });
    await page.route('**/png/**', (route) => route.fulfill({ contentType: 'image/png',
      body: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+XjYkAAAAASUVORK5CYII=', 'base64') }));
    await page.route('https://api.github.com/**', (route) => json(route, { tree: [{ path: 'SemCaptura.kt', type: 'blob' }] }));
    await page.goto('http://localhost:8765/');
    await page.getByRole('heading', { name: 'Painel antigo' }).waitFor();
    await page.locator('#commits').selectOption(two);
    await page.getByRole('heading', { name: 'Painel novo' }).waitFor();
    assert.equal(new URL(page.url()).searchParams.get('commit'), two);
    assert.equal(await page.getByText('Old.kt', { exact: true }).count(), 0);
    await page.locator('summary', { hasText: 'src/' }).click();
    await page.getByRole('button', { name: 'New.kt' }).click();
    assert.equal(new URL(page.url()).searchParams.get('file'), 'src/New.kt');
    await page.reload();
    await page.getByRole('button', { name: 'New.kt' }).waitFor();
    await page.locator('.capture').click();
    await page.locator('dialog[open] img').waitFor();
    await page.getByRole('button', { name: 'Fechar' }).click();
    await page.getByRole('button', { name: 'README.md' }).click();
    await page.getByText('Este arquivo não está associado').waitFor();
    await page.locator('#sha').fill(pending);
    await page.getByRole('button', { name: 'Abrir', exact: true }).click();
    await page.getByText('Este commit ainda não tem capturas publicadas.').waitFor();
    await page.getByRole('button', { name: 'SemCaptura.kt' }).waitFor();
    console.log('Troca entre dois SHAs, filtro, link direto, ampliação e SHA sem capturas verificados.');
  } finally {
    await browser.close();
  }
})().catch((error) => { console.error(error); process.exitCode = 1; });
