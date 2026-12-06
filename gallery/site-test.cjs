const { chromium } = require('playwright');
const assert = require('node:assert/strict');

(async () => {
  const browser = await chromium.launch({ headless: true });
  try {
    const page = await browser.newPage();
    const modern = 'b'.repeat(40), older = 'a'.repeat(40), pending = 'c'.repeat(40);
    await page.route('**/index.json', (route) => route.fulfill({ json: [
      { sha: modern, subject: 'Novo' }, { sha: older, subject: 'Anterior' }
    ] }));
    await page.route('**/commits/*/manifest.json', (route) => {
      const sha = new URL(route.request().url()).pathname.split('/').at(-2);
      if (sha === pending) return route.fulfill({ status: 404 });
      const title = sha === modern ? 'Painel novo' : 'Painel anterior';
      return route.fulfill({ json: { sha, subject: title, inventory: { screens: [
        { id: 'home', title, flow: 'Abrir' }, { id: 'more', title: 'Outras telas', flow: 'Navegar' }
      ] }, captures: [
        { screen: 'home', scenario: 'success', image: 'png/portrait.png' },
        { screen: 'more', scenario: 'empty', image: 'png/more.png' },
        ...(sha === modern ? [{ screen: 'home', scenario: 'success', image: 'png/landscape.png', orientation: 'landscape' }] : [])
      ] } });
    });
    await page.route('**/png/**', (route) => route.fulfill({ contentType: 'image/png',
      body: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+XjYkAAAAASUVORK5CYII=', 'base64') }));
    await page.goto('http://localhost:8765/');
    await page.getByText('Painel novo · 1').waitFor();
    assert.equal(await page.locator('.screen[open]').count(), 1);
    await page.getByText('Outras telas · 1').click();
    assert.equal(await page.locator('.screen[open]').count(), 2);
    await page.getByText('Paisagem', { exact: true }).click();
    await page.locator('.capture img[src$="landscape.png"]').waitFor();
    assert.equal(new URL(page.url()).searchParams.get('orientation'), 'landscape');
    await page.reload();
    await page.locator('.capture img[src$="landscape.png"]').waitFor();
    await page.locator('.capture').click();
    await page.locator('dialog[open] img').waitFor();
    await page.getByRole('button', { name: 'Fechar' }).click();
    await page.locator('#commits').selectOption(older);
    await page.getByText('Este commit ainda não tem capturas nesta orientação.').waitFor();
    await page.getByText('Retrato', { exact: true }).click();
    await page.getByText('Painel anterior · 1').waitFor();
    await page.getByText('Abrir por SHA').click();
    await page.locator('#sha').fill(pending);
    await page.getByRole('button', { name: 'Abrir', exact: true }).click();
    await page.getByText('Este commit ainda não tem capturas publicadas.').waitFor();
    assert.equal(await page.locator('#tree').count(), 0);
    console.log('Commits, seções recolhíveis, orientações, links, ampliação e histórico verificados.');
  } finally {
    await browser.close();
  }
})().catch((error) => { console.error(error); process.exitCode = 1; });
