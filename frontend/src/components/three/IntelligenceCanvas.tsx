import React, { useEffect, useRef, useState } from 'react';
import { Canvas, useFrame } from '@react-three/fiber';
import * as THREE from 'three';
import { Intelligence2DFallbackCenterpiece } from './Intelligence2DFallbackCenterpiece';
import type { ProductWithPrices } from '../../types';

export interface IntelligenceCanvasProps {
  products?: ProductWithPrices[];
  onSelectProduct?: (productId: string) => void;
}

function isWebGLAvailable(): boolean {
  if (typeof window === 'undefined' || typeof document === 'undefined') {
    return false;
  }
  try {
    const canvas = document.createElement('canvas');
    return Boolean(
      window.WebGLRenderingContext &&
        (canvas.getContext('webgl2') || canvas.getContext('webgl') || canvas.getContext('experimental-webgl'))
    );
  } catch {
    return false;
  }
}

interface OrbitalMeshProps {
  paused: boolean;
}

const OrbitalScene: React.FC<OrbitalMeshProps> = ({ paused }) => {
  const coreRef = useRef<THREE.Mesh>(null);
  const outerRingRef = useRef<THREE.Mesh>(null);
  const innerRingRef = useRef<THREE.Mesh>(null);

  useFrame((_, delta) => {
    if (paused) return;
    const dt = Math.min(delta, 0.05);
    if (coreRef.current) {
      coreRef.current.rotation.y += dt * 0.25;
    }
    if (outerRingRef.current) {
      outerRingRef.current.rotation.z += dt * 0.18;
    }
    if (innerRingRef.current) {
      innerRingRef.current.rotation.x -= dt * 0.22;
    }
  });

  return (
    <>
      <ambientLight intensity={0.6} />
      <pointLight position={[4, 4, 4]} intensity={1.4} color="#00F0FF" />
      <pointLight position={[-4, -3, -2]} intensity={0.9} color="#A855F7" />

      <mesh ref={coreRef}>
        <icosahedronGeometry args={[1.05, 1]} />
        <meshStandardMaterial
          color="#6366F1"
          emissive="#00F0FF"
          emissiveIntensity={0.25}
          wireframe
        />
      </mesh>

      <mesh ref={outerRingRef} rotation={[Math.PI / 3, 0.2, 0]}>
        <torusGeometry args={[1.65, 0.02, 12, 64]} />
        <meshBasicMaterial color="#00F0FF" transparent opacity={0.65} />
      </mesh>

      <mesh ref={innerRingRef} rotation={[-Math.PI / 4, 0.4, 0]}>
        <torusGeometry args={[1.35, 0.018, 12, 48]} />
        <meshBasicMaterial color="#A855F7" transparent opacity={0.55} />
      </mesh>
    </>
  );
};

export const IntelligenceCanvas: React.FC<IntelligenceCanvasProps> = ({
  products = [],
  onSelectProduct,
}) => {
  const containerRef = useRef<HTMLDivElement>(null);
  const [webglSupported] = useState<boolean>(() => isWebGLAvailable());
  const [isVisible, setIsVisible] = useState<boolean>(true);
  const [reducedMotion, setReducedMotion] = useState<boolean>(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return false;
    }
    return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  });
  const [contextLost, setContextLost] = useState<boolean>(false);

  useEffect(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return;
    }
    const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
    const onChange = (e: MediaQueryListEvent) => setReducedMotion(e.matches);
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, []);

  useEffect(() => {
    const el = containerRef.current;
    if (!el || typeof IntersectionObserver === 'undefined') {
      return;
    }
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries[0]) {
          setIsVisible(entries[0].isIntersecting);
        }
      },
      { threshold: 0.05 }
    );
    observer.observe(el);
    return () => observer.disconnect();
  }, []);

  if (!webglSupported || contextLost || reducedMotion) {
    return (
      <Intelligence2DFallbackCenterpiece
        products={products}
        onSelectProduct={onSelectProduct}
        reducedMotion={reducedMotion}
        reason={reducedMotion ? 'reduced-motion' : 'webgl-unavailable'}
      />
    );
  }

  return (
    <div
      ref={containerRef}
      data-testid="intelligence-3d-centerpiece"
      className="relative w-full max-w-4xl mx-auto rounded-3xl border border-[var(--glass-border)] bg-[var(--glass-bg)] backdrop-blur-xl shadow-glass overflow-hidden"
    >
      <div className="h-72 sm:h-80 w-full" aria-hidden="true">
        <Canvas
          dpr={[1, 1.5]}
          frameloop={isVisible ? 'always' : 'demand'}
          camera={{ position: [0, 0, 4.4], fov: 42 }}
          onCreated={({ gl }) => {
            const dom = gl.domElement;
            const handleLost = (e: Event) => {
              e.preventDefault();
              setContextLost(true);
            };
            dom.addEventListener('webglcontextlost', handleLost, false);
          }}
        >
          <OrbitalScene paused={!isVisible || reducedMotion} />
        </Canvas>
      </div>
      <div className="px-6 pb-6 pt-2 text-center">
        <p className="text-xs font-bold tracking-widest uppercase text-[var(--accent-cyan)]">
          PricePilot — Orbital Price Intelligence
        </p>
      </div>
    </div>
  );
};

export default IntelligenceCanvas;
