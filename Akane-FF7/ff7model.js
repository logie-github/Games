/* Builds the rigid-segment FF7 field rig from the converted ripped data.
   Every part is baked to world axes at rest and re-parented under pivot groups, so joint rotations act on plain X/Y/Z axes. */
(function () {
  const T = THREE;
  const SHADE_L = new T.Vector3(0.35, 0.75, 0.55).normalize();

  function loadTex(url) {
    const t = new T.TextureLoader().load(url);
    t.magFilter = T.NearestFilter; t.minFilter = T.NearestFilter; t.generateMipmaps = false; t.colorSpace = T.SRGBColorSpace;
    return t;
  }

  window.buildAkane = function () {
    const D = window.AKANE, TX = window.AKANE_TEX;
    const tex = {}; for (const k in TX) tex[k] = loadTex(TX[k]);
    const bodyMat = new T.MeshBasicMaterial({ vertexColors: true, side: T.DoubleSide });
    const decal = (map) => new T.MeshBasicMaterial({ map, transparent: true, alphaTest: 0.5, side: T.DoubleSide, polygonOffset: true, polygonOffsetFactor: -2, polygonOffsetUnits: -2 });
    const mats = {
      body: bodyMat, eyeA: decal(tex.eye1), eyeB: decal(tex.eye1), mouth: decal(tex.mouth3),
      blush: new T.MeshBasicMaterial({ map: tex.blush, transparent: true, depthWrite: false, side: T.DoubleSide, polygonOffset: true, polygonOffsetFactor: -3, polygonOffsetUnits: -3 }),
      sweat: new T.MeshBasicMaterial({ map: tex.sweat, transparent: true, alphaTest: 0.5, side: T.DoubleSide, polygonOffset: true, polygonOffsetFactor: -3, polygonOffsetUnits: -3 })
    };

    const zup = new T.Matrix4().makeRotationX(-Math.PI / 2);
    const joints = {}, hairGeos = [], parts = {};
    const worldPos = new Map();

    function mk(n, parentWorld, parentPos, parent) {
      const local = n.matrix ? new T.Matrix4().set(...n.matrix) : new T.Matrix4();
      const world = new T.Matrix4().multiplyMatrices(parentWorld, local);
      const wp = new T.Vector3().setFromMatrixPosition(world);
      const g = new T.Group(); g.name = n.name;
      g.position.copy(wp).sub(parentPos);
      parent.add(g);
      const m = /Bone\d+_(.+)$/.exec(n.name); if (m) joints[m[1]] = g; else if (/BoneRoot/.test(n.name)) joints.root = g;
      for (const me of n.meshes) {
        for (const grp of D.geoms[me.geom]) {
          const geo = new T.BufferGeometry();
          const pos = new T.Float32BufferAttribute(grp.pos, 3);
          pos.applyMatrix4(world);
          for (let i = 0; i < pos.count; i++) pos.setXYZ(i, pos.getX(i) - wp.x, pos.getY(i) - wp.y, pos.getZ(i) - wp.z);
          geo.setAttribute('position', pos);
          geo.setAttribute('uv', new T.Float32BufferAttribute(grp.uv, 2));
          if (grp.mat === 'body') {
            // baked flat lighting per face, from the rest-pose face normal
            const lum = new Float32Array(pos.count);
            const a = new T.Vector3(), b = new T.Vector3(), c = new T.Vector3(), nrm = new T.Vector3();
            for (let i = 0; i < pos.count; i += 3) {
              a.fromBufferAttribute(pos, i); b.fromBufferAttribute(pos, i + 1); c.fromBufferAttribute(pos, i + 2);
              nrm.subVectors(c, b).cross(a.clone().sub(b)).normalize();
              const l = 0.84 + 0.16 * Math.abs(nrm.dot(SHADE_L));
              lum[i] = lum[i + 1] = lum[i + 2] = l;
            }
            geo.userData = { shade: Float32Array.from(grp.col), tag: grp.tag, base: Float32Array.from(grp.col), lum };
            geo.setAttribute('color', new T.BufferAttribute(new Float32Array(pos.count * 3), 3));
            applyColor(geo, new T.Color(0xe0481c));
            if (grp.tag.some(t => t === 1)) hairGeos.push(geo);
          }
          const mesh = new T.Mesh(geo, mats[grp.mat]); mesh.userData.kind = grp.mat; g.add(mesh);
          (parts[n.name] = parts[n.name] || []).push(mesh);
        }
      }
      for (const c of n.children) mk(c, world, wp, g);
      return g;
    }

    function applyColor(geo, hair) {
      const u = geo.userData, col = geo.attributes.color, n = col.count;
      const lin = new T.Color(hair); // setHex converts to linear; hair colour is in linear working space like the rest
      for (let i = 0; i < n; i++) {
        const l = u.lum[i];
        if (u.tag[i] === 1) col.setXYZ(i, lin.r * u.base[i * 3] * l, lin.g * u.base[i * 3] * l, lin.b * u.base[i * 3] * l);
        else col.setXYZ(i, srgbToLin(u.base[i * 3]) * l, srgbToLin(u.base[i * 3 + 1]) * l, srgbToLin(u.base[i * 3 + 2]) * l);
      }
      col.needsUpdate = true;
    }
    function srgbToLin(c) { return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4); }

    const root = new T.Group(); const holder = new T.Group(); root.add(holder);
    const top = D.tree[0];
    const rig = new T.Group(); holder.add(rig);
    mk(top, zup, new T.Vector3(), rig);

    // normalise: feet on the floor, ~3 units tall
    root.updateMatrixWorld(true);
    const box = new T.Box3().setFromObject(root);
    const s = 3.0 / (box.max.y - box.min.y);
    holder.scale.setScalar(s); holder.position.y = -box.min.y * s;

    // sides: "l" is the joint whose world x is larger (her left as seen from the front)
    root.updateMatrixWorld(true);
    const wx = (g) => new T.Vector3().setFromMatrixPosition(g.matrixWorld).x;
    const L = {}, R = {};
    for (const k of ['uparm', 'foarm', 'hand', 'femur', 'tibia', 'foot']) {
      const a = joints['l_' + k], b = joints['r_' + k];
      if (wx(a) >= wx(b)) { L[k] = a; R[k] = b; } else { L[k] = b; R[k] = a; }
    }

    // face: find the decal meshes for expression swaps
    const decals = { blush: [], sweat: [], eyeA: [], eyeB: [], mouth: [] };
    root.traverse(o => { if (o.isMesh && decals[o.userData.kind]) decals[o.userData.kind].push(o); });

    const EXPR = {
      flustered: { eye: 'eye1', blink: 'eye2', mouth: 'mouth3', blush: true, sweat: true },
      smile: { eye: 'eye3', blink: 'eye3', mouth: 'mouth1', blush: true, sweat: false },
      neutral: { eye: 'eye1', blink: 'eye2', mouth: 'mouth1', blush: false, sweat: false },
      worried: { eye: 'eye5', blink: 'eye2', mouth: 'mouth3', blush: true, sweat: true }
    };
    const state = { anim: 'fidget', expr: 'flustered', t: 0, blinkT: 2.5, blinking: false };
    function setFace() {
      const e = EXPR[state.expr];
      const eye = tex[state.blinking ? e.blink : e.eye];
      mats.eyeA.map = eye; mats.eyeB.map = eye; mats.mouth.map = tex[e.mouth];
      mats.eyeA.needsUpdate = mats.eyeB.needsUpdate = mats.mouth.needsUpdate = true;
      decals.blush.forEach(m => m.visible = e.blush); decals.sweat.forEach(m => m.visible = e.sweat);
    }
    setFace();

    const rest = {};
    const J = { hip: joints.hip, chest: joints.chest, head: joints.head, L, R, root: joints.root };
    // Euler orders: arms yaw-first so a bent forearm can swing across the body
    for (const a of [L, R]) { a.uparm.rotation.order = 'YXZ'; a.foarm.rotation.order = 'YXZ'; }
    for (const k of ['hip', 'chest', 'head']) rest[k] = J[k].position.clone();

    function pose(dt) {
      state.t += dt; const t = state.t;
      const hip = J.hip, chest = J.chest, head = J.head;
      hip.position.copy(rest.hip); hip.rotation.set(0, 0, 0); chest.rotation.set(0, 0, 0); head.rotation.set(0, 0, 0);
      for (const a of [L, R]) { a.uparm.rotation.set(0, 0, 0); a.foarm.rotation.set(0, 0, 0); a.hand.rotation.set(0, 0, 0); }
      for (const a of [L, R]) { a.femur.rotation.set(0, 0, 0); a.tibia.rotation.set(0, 0, 0); a.foot.rotation.set(0, 0, 0); }
      const bob = (amp) => { hip.position.y = rest.hip.y + amp; };
      const k = state.anim;
      if (k === 'idle') {
        const b = Math.sin(t * 2.2); bob(b * 0.008); chest.rotation.x = b * 0.015;
        head.rotation.y = Math.sin(t * 0.7) * 0.14; head.rotation.x = Math.sin(t * 1.3) * 0.03;
        L.uparm.rotation.z = 0.06; R.uparm.rotation.z = -0.06;
      } else if (k === 'walk' || k === 'run') {
        const run = k === 'run', sp = run ? 11 : 6.5, amp = run ? 0.9 : 0.5, p = t * sp, s = Math.sin(p), c = Math.cos(p);
        bob(Math.abs(c) * (run ? 0.06 : 0.025) - 0.02);
        chest.rotation.x = run ? -0.16 : -0.02; chest.rotation.y = s * (run ? 0.14 : 0.07); head.rotation.y = -s * 0.06;
        L.femur.rotation.x = s * amp; R.femur.rotation.x = -s * amp;
        L.tibia.rotation.x = Math.max(0, -c) * amp * 1.3 + (run ? 0.2 : 0); R.tibia.rotation.x = Math.max(0, c) * amp * 1.3 + (run ? 0.2 : 0);
        L.uparm.rotation.x = -s * amp * 0.85; R.uparm.rotation.x = s * amp * 0.85;
        L.uparm.rotation.z = 0.06; R.uparm.rotation.z = -0.06;
        L.foarm.rotation.x = run ? -1.2 : -0.3 - Math.max(0, s) * 0.3; R.foarm.rotation.x = run ? -1.2 : -0.3 - Math.max(0, -s) * 0.3;
      } else if (k === 'fidget') {
        const sw = Math.sin(t * 2.4), sw2 = Math.sin(t * 4.8);
        hip.rotation.y = sw * 0.05; bob(Math.abs(sw2) * 0.004);
        chest.rotation.z = -0.03 + sw * 0.02; chest.rotation.y = sw * 0.06;
        head.rotation.z = 0.14 + sw * 0.03; head.rotation.y = -0.38 + sw * 0.05; head.rotation.x = 0.06;
        L.uparm.rotation.set(-0.3, 0, 0.0); L.foarm.rotation.set(-1.2, -1.0, 0);
        R.uparm.rotation.set(-0.55, 0, -0.1); R.foarm.rotation.set(-1.4 + sw2 * 0.04, 0.85, 0);
        R.femur.rotation.set(-0.02, 0.18, 0.08); L.femur.rotation.set(0.04, -0.08, -0.03);
      } else if (k === 'wave') {
        const w = Math.sin(t * 8);
        bob(Math.sin(t * 2.2) * 0.006); head.rotation.z = 0.08; head.rotation.y = 0.1;
        R.uparm.rotation.set(0, 0, -2.65); R.foarm.rotation.set(0, 0, w * 0.5 - 0.1);
        L.uparm.rotation.z = 0.06;
      }
    }
    function blink(dt) {
      state.blinkT -= dt;
      if (state.blinkT <= 0) { state.blinking = !state.blinking; state.blinkT = state.blinking ? 0.13 : 2 + Math.random() * 3; setFace(); }
    }

    let tris = 0;
    root.traverse(o => { if (o.isMesh && o.userData.kind === 'body') tris += o.geometry.attributes.position.count / 3; });

    return {
      root, mats: Object.values(mats), tris: Math.round(tris), state, joints,
      update(dt) { pose(dt); blink(dt); },
      setHair(hex) { const c = new T.Color(hex); hairGeos.forEach(g => applyColor(g, c)); },
      setExpression(e) { state.expr = e; state.blinking = false; state.blinkT = 2; setFace(); },
      setAnim(a) { state.anim = a; }
    };
  };
})();
