// No production traffic. The unchanged legacy web page is the guest;
// the fixture supplies signaling and a real local WebRTC host.
import { chromium } from 'playwright';
import assert from 'node:assert/strict';

const base = 'http://127.0.0.1:8080';
const fixture = `
let host, hostAudio, started = false, channelClosed = false, pending = [];
const handlers = new Map();
const deliver = (event, payload) => queueMicrotask(() => handlers.get(event)?.({payload}));
async function startHost() {
  if (started) return;
  started = true;
  host = new RTCPeerConnection({iceServers: []});
  globalThis.__thHost = host;
  hostAudio = new AudioContext();
  await hostAudio.resume();
  const oscillator = hostAudio.createOscillator();
  oscillator.frequency.value = 440;
  const gain = hostAudio.createGain();
  gain.gain.value = 0.1;
  const stream = hostAudio.createMediaStreamDestination();
  oscillator.connect(gain); gain.connect(stream); oscillator.start();
  for (const track of stream.stream.getAudioTracks()) host.addTrack(track, stream.stream);
  host.onicecandidate = ({candidate}) => {
    if (candidate) deliver('ice', {sdp: candidate.candidate, sdpMid: candidate.sdpMid, sdpMLineIndex: candidate.sdpMLineIndex});
  };
  await host.setLocalDescription(await host.createOffer());
  deliver('offer', {type: host.localDescription.type, sdp: host.localDescription.sdp});
}
export function createClient() {
  const channel = {
    on(_, filter, fn) { handlers.set(filter.event, fn); return channel; },
    subscribe(fn) { queueMicrotask(() => fn('SUBSCRIBED')); return channel; },
    async send(message) {
      const {event, payload} = message;
      if (event === 'peer-ready') await startHost();
      if (event === 'answer') {
        await host.setRemoteDescription(payload);
        for (const c of pending.splice(0)) await host.addIceCandidate(c);
      }
      if (event === 'ice') {
        const c = {candidate: payload.sdp, sdpMid: payload.sdpMid, sdpMLineIndex: payload.sdpMLineIndex};
        if (host?.remoteDescription) await host.addIceCandidate(c); else pending.push(c);
      }
      if (event === 'hangup') {
        globalThis.__thHangup = true;
        host?.close();
        await hostAudio?.close();
      }
      return 'ok';
    }
  };
  return {
    channel() { return channel; },
    async removeChannel() { channelClosed = true; globalThis.__thChannelClosed = true; handlers.clear(); return 'ok'; }
  };
}
`;
const browser = await chromium.launch({headless: true, args: [
  '--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream',
  '--autoplay-policy=no-user-gesture-required'
]});
const context = await browser.newContext({
  userAgent: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/130.0.0.0 Safari/537.36',
  permissions: ['microphone']
});
const actions = [];
try {
  await context.addInitScript(() => {
    globalThis.__thPeers = [];
    globalThis.__thMicStreams = [];
    const PC = globalThis.RTCPeerConnection;
    globalThis.RTCPeerConnection = class extends PC {
      constructor(...args) { super(...args); globalThis.__thPeers.push(this); }
    };
    const devices = navigator.mediaDevices;
    if (devices) {
      const get = devices.getUserMedia.bind(devices);
      devices.getUserMedia = async (...args) => {
        const stream = await get(...args);
        globalThis.__thMicStreams.push(stream);
        return stream;
      };
    }
  });
  await context.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin === base) return route.continue();
    if (url.hostname === 'cdn.jsdelivr.net') return route.fulfill({
      status: 200, contentType: 'application/javascript', body: fixture,
      headers: {'access-control-allow-origin': '*'}
    });
    if (url.hostname === 'efibfevyiepkwpnobaro.supabase.co' && url.pathname === '/functions/v1/th-voice-room') {
      const headers = {'access-control-allow-origin': '*', 'access-control-allow-headers': '*', 'access-control-allow-methods': 'POST,OPTIONS'};
      if (route.request().method() === 'OPTIONS') return route.fulfill({status: 204, headers});
      const {action} = route.request().postDataJSON();
      actions.push(action);
      let result;
      if (action === 'join') result = {success: true, room_id: 'local-fixture', participant_token: 'fixture-only', room_secret: 'fixture-only'};
      else if (action === 'ice') result = {ice_servers: [{urls: 'stun:127.0.0.1:9'}]};
      else if (action === 'leave' || action === 'heartbeat') result = {success: true};
      else return route.fulfill({status: 400, headers, body: '{}'});
      return route.fulfill({status: 200, headers, contentType: 'application/json', body: JSON.stringify(result)});
    }
    return route.abort();
  });
  const page = await context.newPage();
  const errors = [];
  page.on('pageerror', e => errors.push(String(e)));
  await page.goto(base + '/windows/play/');
  for (const digit of '123456') await page.locator('[data-digit="' + digit + '"]').click();
  await page.locator('#connectButton').click();
  await page.locator('#callView').waitFor({state: 'visible'});
  await page.waitForFunction(async () => {
    const guest = globalThis.__thPeers.find(p => p !== globalThis.__thHost);
    if (!guest || guest.connectionState !== 'connected') return false;
    const inbound = [...(await guest.getStats()).values()].find(s => s.type === 'inbound-rtp' && s.kind === 'audio');
    return inbound?.packetsReceived > 10 && inbound?.bytesReceived > 100 && document.querySelector('#remoteAudio').srcObject?.getAudioTracks().length === 1;
  }, null, {timeout: 30000});
  assert.equal(await page.locator('#micButton').getAttribute('aria-pressed'), 'false');
  assert.equal(await page.evaluate(() => globalThis.__thMicStreams.length), 0);
  await page.locator('#micButton').click();
  await page.waitForFunction(async () => {
    if (document.querySelector('#micButton').getAttribute('aria-pressed') !== 'true') return false;
    const inbound = [...(await globalThis.__thHost.getStats()).values()].find(s => s.type === 'inbound-rtp' && s.kind === 'audio');
    return inbound?.packetsReceived > 10 && inbound?.bytesReceived > 100;
  }, null, {timeout: 30000});
  await page.locator('#micButton').click();
  await page.waitForFunction(() => document.querySelector('#micButton').getAttribute('aria-pressed') === 'false' &&
    globalThis.__thMicStreams.every(s => s.getTracks().every(t => t.readyState === 'ended')));
  await page.locator('#endButton').click();
  await page.locator('#dialerView').waitFor({state: 'visible'});
  assert.equal(await page.evaluate(() => !!globalThis.__thHangup && !!globalThis.__thChannelClosed &&
    document.querySelector('#remoteAudio').srcObject === null && globalThis.__thPeers.every(p => p.connectionState === 'closed')), true);
  assert.ok(actions.includes('join') && actions.includes('ice') && actions.includes('leave'));
  assert.deepEqual(errors, []);
  console.log('PASS: unchanged legacy web client, actual local WebRTC audio RTP in both directions, default mute, microphone track release and hangup; fixture signaling and synthetic audio, not physical devices or TURN');
} finally {
  await context.close();
  await browser.close();
}
