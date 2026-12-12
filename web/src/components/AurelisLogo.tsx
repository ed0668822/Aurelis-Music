import React, { useState } from 'react';
import { Music } from 'lucide-react';

export const AurelisMark: React.FC<{ size?: number; className?: string }> = ({
  size = 32,
  className = '',
}) => (
  <svg
    xmlns="http://www.w3.org/2000/svg"
    viewBox="0 0 108 108"
    width={size}
    height={size}
    className={className}
    aria-hidden="true"
  >
    <defs>
      <linearGradient id="aurelis-bg" x1="0" y1="0" x2="1" y2="1">
        <stop stopColor="#303138" />
        <stop offset="0.48" stopColor="#141417" />
        <stop offset="1" stopColor="#060608" />
      </linearGradient>
    </defs>
    <rect width="108" height="108" rx="24" fill="url(#aurelis-bg)" />
    <path
      fill="white"
      d="M45,38 C45,36.3 46.2,34.7 48,34.3 L73,27.4 C75.1,26.8 77,28.2 77,30.5 L77,63 L72,63 L72,35 L50,40.9 L50,72 L45,72 Z"
    />
    <path
      fill="white"
      d="M48.7,68.5 C44.8,66.0 38.4,66.5 33.3,70.7 C28.7,74.6 28.2,79.4 31.6,81.5 C35.6,84.2 43.7,81.9 48.6,78.1 C52.9,74.6 52.7,70.8 48.7,68.5 Z"
    />
    <path
      fill="white"
      d="M74.7,60.1 C70.8,57.6 64.1,58.3 59.2,62.2 C54.7,65.9 54.1,70.6 57.7,72.8 C61.9,75.3 69.8,73.1 74.4,69.2 C78.8,65.8 78.7,62.4 74.7,60.1 Z"
    />
  </svg>
);

export const ArtworkImage: React.FC<{
  src: string;
  alt: string;
  accentHex?: string;
  className?: string;
}> = ({ src, alt, accentHex = '#2C2C2E', className = '' }) => {
  const [failed, setFailed] = useState(false);

  if (!src || failed) {
    return (
      <div
        className={`flex items-center justify-center text-white/75 select-none ${className}`}
        style={{
          background: `linear-gradient(135deg, ${accentHex} 0%, #141417 100%)`,
        }}
        role="img"
        aria-label={alt}
      >
        <Music className="w-1/3 h-1/3 opacity-70" />
      </div>
    );
  }

  return (
    <img
      src={src}
      alt={alt}
      referrerPolicy="no-referrer"
      onError={() => setFailed(true)}
      className={`object-cover ${className}`}
    />
  );
};
