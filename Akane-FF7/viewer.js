(function () {
  const T = THREE;
  const canvas = document.getElementById('stage');
  const renderer = new T.WebGLRenderer({ canvas, antialias: false });
  const scene = new T.Scene();
  scene.background = new T.Color(0x0d1440);
  scene.fog = new T.Fog(0x0d1440, 14, 30);

  const camera = new T.PerspectiveCamera(32, 1, 0.1, 100);
  scene.add(new T.AmbientLight(0xffffff, 0.95));
  const sun = new T.DirectionalLight(0xfff2e0, 1.35); sun.position.set(3, 6, 5); scene.add(sun);
  const fill = new T.DirectionalLight(0x8aa8ff, 0.35); fill.position.set(-4, 2, -3); scene.add(fill);

  // floor: FF7-style checker disc
  const fc = document.createElement('canvas'); fc.width = fc.height = 64;
  const fg = fc.getContext('2d');
  for (let y = 0; y < 8; y++) for (let x = 0; x < 8; x++) { fg.fillStyle = (x + y) % 2 ? '#26356f' : '#2f4086'; fg.fillRect(x * 8, y * 8, 8, 8); }
  const ft = new T.CanvasTexture(fc); ft.magFilter = T.NearestFilter; ft.minFilter = T.NearestFilter; ft.wrapS = ft.wrapT = T.RepeatWrapping; ft.repeat.set(8, 8);
  ft.colorSpace = T.SRGBColorSpace;
  const floor = new T.Mesh(new T.CircleGeometry(8, 24), new T.MeshBasicMaterial({ map: ft, fog: true }));
  floor.rotation.x = -Math.PI / 2; scene.add(floor);

  const akane = window.buildAkane();
  scene.add(akane.root);
  akane.root.updateMatrixWorld(true);

  // PS1-style vertex snapping injected into every model material
  const snapU = { value: new T.Vector2(160, 120) };
  const snapOn = { value: 1 };
  for (const m of akane.mats) {
    m.onBeforeCompile = (sh) => {
      sh.uniforms.uSnapRes = snapU; sh.uniforms.uSnapOn = snapOn;
      sh.vertexShader = 'uniform vec2 uSnapRes;\nuniform float uSnapOn;\n' + sh.vertexShader.replace(
        '#include <project_vertex>',
        `#include <project_vertex>
         if (uSnapOn > 0.5) { vec2 ndc = gl_Position.xy / gl_Position.w; ndc = floor(ndc * uSnapRes * 0.5 + 0.5) / (uSnapRes * 0.5); gl_Position.xy = ndc * gl_Position.w; }`
      );
    };
    m.needsUpdate = true;
  }

  // ---- orbit camera ----
  const orb = { yaw: 0.45, pitch: 0.1, dist: 7.5, target: new T.Vector3(0, 1.5, 0) };
  let dragging = false, lx = 0, ly = 0, userMoved = false;
  canvas.addEventListener('pointerdown', e => { dragging = true; lx = e.clientX; ly = e.clientY; canvas.setPointerCapture(e.pointerId); });
  canvas.addEventListener('pointerup', () => dragging = false);
  canvas.addEventListener('pointermove', e => {
    if (!dragging) return;
    orb.yaw -= (e.clientX - lx) * 0.008; orb.pitch = Math.max(-0.2, Math.min(1.3, orb.pitch + (e.clientY - ly) * 0.006));
    lx = e.clientX; ly = e.clientY; userMoved = true;
  });
  canvas.addEventListener('wheel', e => { e.preventDefault(); orb.dist = Math.max(3.5, Math.min(18, orb.dist * (1 + Math.sign(e.deltaY) * 0.08))); }, { passive: false });

  // ---- UI ----
  const $ = id => document.getElementById(id);
  const hairColors = [['#e0481c', 'Red-orange'], ['#c22a1a', 'Crimson'], ['#ee7a22', 'Orange'], ['#b4532c', 'Copper'], ['#a8714f', 'Light brown'], ['#f2c46b', 'Blonde']];
  const hairSw = $('hairSw');
  function setHair(hex) {
    akane.setHair(hex); $('hairCol').value = hex;
    [...hairSw.children].forEach(b => b.classList.toggle('on', b.dataset.c === hex));
  }
  hairColors.forEach(([c, n]) => {
    const b = document.createElement('button'); b.className = 'sw'; b.style.background = c; b.title = n; b.dataset.c = c;
    b.onclick = () => setHair(c); hairSw.appendChild(b);
  });
  $('hairCol').oninput = e => setHair(e.target.value);

  function group(id, items, cb, initial) {
    const el = $(id);
    items.forEach(([k, label]) => {
      const b = document.createElement('button'); b.textContent = label; b.dataset.k = k;
      b.onclick = () => { [...el.children].forEach(x => x.classList.toggle('on', x === b)); cb(k); };
      if (k === initial) b.classList.add('on'); el.appendChild(b);
    });
  }
  group('anim', [['fidget', 'Fidget'], ['idle', 'Idle'], ['walk', 'Walk'], ['run', 'Run'], ['wave', 'Wave']], k => akane.setAnim(k), 'fidget');
  group('expr', [['flustered', 'Flustered'], ['worried', 'Worried'], ['smile', 'Smile'], ['neutral', 'Neutral']], k => akane.setExpression(k), 'flustered');

  let lowres = true, spin = true;
  $('snap').onchange = e => snapOn.value = e.target.checked ? 1 : 0;
  $('lowres').onchange = e => { lowres = e.target.checked; resize(); };
  $('wire').onchange = e => { for (const m of akane.mats) m.wireframe = e.target.checked; };
  $('spin').onchange = e => spin = e.target.checked;
  setHair('#e0481c');
  $('info').textContent = 'Drag: rotate   Wheel: zoom   ·   ~' + akane.tris + ' triangles';

  function resize() {
    const w = innerWidth, h = innerHeight, s = lowres ? 0.5 : 1;
    const rw = Math.max(2, Math.round(w * s * (lowres ? 1 : Math.min(devicePixelRatio, 2) / s)));
    const rh = Math.max(2, Math.round(h * s * (lowres ? 1 : Math.min(devicePixelRatio, 2) / s)));
    renderer.setPixelRatio(1); renderer.setSize(rw, rh, false);
    camera.aspect = w / h; camera.updateProjectionMatrix();
    snapU.value.set(lowres ? rw : Math.round(w * 0.4), lowres ? rh : Math.round(h * 0.4));
  }
  addEventListener('resize', resize); resize();

  let last = performance.now();
  function frame(now) {
    const dt = Math.min(0.05, (now - last) / 1000); last = now;
    if (spin && !dragging) orb.yaw += dt * 0.35;
    akane.update(dt);
    const cp = Math.cos(orb.pitch);
    camera.position.set(orb.target.x + Math.sin(orb.yaw) * cp * orb.dist, orb.target.y + Math.sin(orb.pitch) * orb.dist, orb.target.z + Math.cos(orb.yaw) * cp * orb.dist);
    camera.lookAt(orb.target);
    renderer.render(scene, camera);
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);
  window.__akane = { akane, orb, setHair };
})();
